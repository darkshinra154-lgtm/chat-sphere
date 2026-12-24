import { buildOtpEmailTemplate, sendBrevoEmail } from '../brevo.mjs';
import { verifyGoogleIdToken } from '../googleAuth.mjs';
import {
  matchRoute,
  publicUser,
  readJsonBody,
  requireAuth,
  selfUser,
  sendError,
  sendJson,
} from '../httpUtils.mjs';
import {
  generateOtp,
  generateToken,
  hashPassword,
  isValidEmail,
  isValidUsername,
  logAudit,
  sanitizeString,
  sha256,
  signJwt,
  verifyJwt,
  verifyPassword,
} from '../security.mjs';

function issueSession({ db, config, user, deviceName = 'Android Device', platform = 'android', publicKey = null }) {
  const maxDevices = db.getFlags().multi_device_linking?.config?.maxDevices || 5;
  const activeDevices = db.list('devices').filter((d) => d.userId === user.id && !d.revokedAt);
  let device = activeDevices.find((d) => d.deviceName === deviceName && d.platform === platform);
  if (!device) {
    if (activeDevices.length >= maxDevices) {
      const oldest = activeDevices.sort((a, b) => new Date(a.lastSeenAt) - new Date(b.lastSeenAt))[0];
      oldest.revokedAt = new Date().toISOString();
    }
    device = {
      id: db.newId('dev'),
      userId: user.id,
      deviceName: sanitizeString(deviceName, 80) || 'Device',
      platform: sanitizeString(platform, 24) || 'android',
      devicePublicKey: publicKey ? String(publicKey).slice(0, 512) : null,
      linkedAt: new Date().toISOString(),
      lastSeenAt: new Date().toISOString(),
      revokedAt: null,
      trustedState: 'trusted',
    };
    db.list('devices').push(device);
    db.markDirty('devices');
  } else {
    device.lastSeenAt = new Date().toISOString();
    if (publicKey) device.devicePublicKey = String(publicKey).slice(0, 512);
    db.markDirty('devices');
  }

  const sessionId = db.newId('ses');
  const refreshRaw = generateToken(32);
  const expiresAt = new Date(Date.now() + config.refreshTokenTtlSec * 1000).toISOString();
  const session = {
    id: sessionId,
    userId: user.id,
    deviceId: device.id,
    refreshTokenHash: sha256(refreshRaw),
    issuedAt: new Date().toISOString(),
    expiresAt,
    revokedAt: null,
    lastSeenAt: new Date().toISOString(),
  };
  db.list('sessions').push(session);
  db.markDirty('sessions');

  const accessToken = signJwt({ sub: user.id, sid: sessionId, did: device.id, type: 'access' }, config.jwtAccessSecret, config.accessTokenTtlSec);
  const refreshToken = signJwt({ sub: user.id, sid: sessionId, jti: refreshRaw, type: 'refresh' }, config.jwtRefreshSecret, config.refreshTokenTtlSec);

  return {
    accessToken,
    refreshToken,
    expiresInSec: config.accessTokenTtlSec,
    device,
  };
}

function createEmailChallenge({ db, config, email, purpose, userId = null }) {
  const emailHash = sha256(email.toLowerCase());
  const now = Date.now();
  // Remove previous unused challenges for same email+purpose
  for (const c of db.list('auth_challenges')) {
    if (c.destinationHash === emailHash && c.purpose === purpose && !c.consumedAt) {
      c.consumedAt = new Date().toISOString();
    }
  }
  const otp = generateOtp(6);
  const challenge = {
    id: db.newId('chl'),
    userId,
    destinationHash: emailHash,
    challengeHash: sha256(`${emailHash}:${purpose}:${otp}`),
    purpose,
    attempts: 0,
    maxAttempts: 5,
    expiresAt: new Date(now + config.otpTtlMs).toISOString(),
    consumedAt: null,
    createdAt: new Date().toISOString(),
  };
  db.list('auth_challenges').push(challenge);
  db.markDirty('auth_challenges');
  return { otp, challenge };
}

export async function handleAuthAndUserRoutes({ req, res, pathname, url, method, db, config, wsHub, rateLimiter, requestId }) {
  const clientIp = req.socket?.remoteAddress || 'unknown';

  // Public server config & Feature Flags
  if (method === 'GET' && pathname === '/v1/config/flags') {
    const flags = db.getFlags();
    const releases = db.list('app_releases').sort((a, b) => (b.versionCode || 0) - (a.versionCode || 0));
    sendJson(res, 200, {
      appName: 'ديجيتال',
      appNameEn: 'Digital',
      serverVersion: '1.0.0',
      authMethods: {
        emailPassword: true,
        emailOtpProvider: 'brevo',
        brevoConfigured: Boolean(config.brevoApiKey && config.brevoSenderEmail),
        googleOAuthConfigured: Boolean(config.googleClientId),
        googleClientId: config.googleClientId || null,
        phoneAuthSupported: false,
      },
      webrtc: {
        stunUrls: config.stunUrls,
        turnConfigured: config.turnUrls.length > 0,
        sfuConfigured: Boolean(config.sfuUrl),
      },
      latestRelease: releases[0] || null,
      flags,
    });
    return true;
  }

  // Register with Email + Password (NO phone number auth!)
  if (method === 'POST' && pathname === '/v1/auth/register') {
    const rl = rateLimiter.check(`reg:${clientIp}`, 15, 60_000);
    if (!rl.allowed) { sendError(res, 429, 'RATE_LIMITED', 'محاولات كثيرة، حاول لاحقًا.', requestId); return true; }

    const body = await readJsonBody(req);
    const email = sanitizeString(body.email, 254).toLowerCase();
    const password = String(body.password || '');
    const displayName = sanitizeString(body.displayName, 80);
    const username = body.username ? sanitizeString(body.username, 32).toLowerCase() : null;

    if (!isValidEmail(email)) {
      sendError(res, 400, 'INVALID_EMAIL', 'يرجى إدخال بريد إلكتروني صحيح.', requestId);
      return true;
    }
    if (password.length < 8) {
      sendError(res, 400, 'WEAK_PASSWORD', 'كلمة المرور يجب أن لا تقل عن 8 أحرف.', requestId);
      return true;
    }
    if (displayName.length < 2) {
      sendError(res, 400, 'INVALID_NAME', 'الاسم المعروض مطلوب.', requestId);
      return true;
    }
    if (username && !isValidUsername(username)) {
      sendError(res, 400, 'INVALID_USERNAME', 'اسم المستخدم يجب أن يحتوي حروفًا إنجليزية أو أرقامًا أو نقطة أو شرطة سفلية (3-32).', requestId);
      return true;
    }
    if (username && db.list('users').some((u) => u.username === username)) {
      sendError(res, 409, 'USERNAME_TAKEN', 'اسم المستخدم مستخدم بالفعل.', requestId);
      return true;
    }

    const existing = db.list('users').find((u) => u.email === email && u.accountState !== 'deleted');
    if (existing && existing.emailVerified) {
      // Uniform message to prevent account enumeration
      sendJson(res, 202, {
        status: 'verification_required',
        emailDelivery: 'processed',
        message: 'إذا كان البريد صالحًا، تم إرسال رسالة تحقق إليه.',
      });
      return true;
    }

    let user = existing;
    if (!user) {
      user = {
        id: db.newId('usr'),
        email,
        username,
        displayName,
        bio: '',
        avatarMediaId: null,
        passwordHash: hashPassword(password),
        emailVerified: false,
        accountState: 'pending_verification',
        platformRole: db.list('users').length === 0 ? 'admin' : 'user',
        isBusiness: false,
        twoStepEnabled: false,
        twoStepPinHash: null,
        usernameKeyEnabled: false,
        termsAcceptedVersion: sanitizeString(body.termsVersion || '1.0', 20),
        termsAcceptedAt: new Date().toISOString(),
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        deletedAt: null,
      };
      db.list('users').push(user);
      db.list('privacy_settings').push({
        userId: user.id,
        lastSeenVisibility: 'contacts',
        onlineVisibility: 'contacts',
        avatarVisibility: 'everyone',
        bioVisibility: 'contacts',
        statusVisibility: 'contacts',
        groupsAddPolicy: 'everyone',
        callsPolicy: 'everyone',
        readReceipts: true,
        typingIndicator: true,
        silenceUnknownCallers: false,
        strictProtectMode: false,
        defaultDisappearingHours: 0,
        updatedAt: new Date().toISOString(),
      });
      db.markDirty('users');
      db.markDirty('privacy_settings');
    } else {
      user.displayName = displayName;
      user.passwordHash = hashPassword(password);
      user.updatedAt = new Date().toISOString();
      db.markDirty('users');
    }

    const { otp, challenge } = createEmailChallenge({ db, config, email, purpose: 'email_verify', userId: user.id });
    logAudit(db, { actorUserId: user.id, action: 'auth.register_requested', targetType: 'user', targetId: user.id, requestId });
    await db.commit();

    const template = buildOtpEmailTemplate({ otp, purpose: 'email_verify' });
    const delivery = await sendBrevoEmail({ config, toEmail: email, toName: displayName, ...template });

    sendJson(res, 201, {
      status: 'verification_required',
      challengeId: challenge.id,
      emailDelivery: delivery.sent ? 'sent' : delivery.reason,
      emailMessage: delivery.sent ? 'تم إرسال رمز التحقق إلى بريدك الإلكتروني.' : delivery.message,
      expiresInSec: Math.floor(config.otpTtlMs / 1000),
    });
    return true;
  }

  // Verify email OTP to activate account
  if (method === 'POST' && pathname === '/v1/auth/verify-email') {
    const body = await readJsonBody(req);
    const email = sanitizeString(body.email, 254).toLowerCase();
    const otp = sanitizeString(body.otp, 12);
    const emailHash = sha256(email);
    const challenge = db.list('auth_challenges').find((c) => c.destinationHash === emailHash && c.purpose === 'email_verify' && !c.consumedAt);

    if (!challenge) {
      sendError(res, 400, 'CHALLENGE_NOT_FOUND', 'لا يوجد طلب تحقق نشط لهذا البريد.', requestId);
      return true;
    }
    if (new Date(challenge.expiresAt).getTime() <= Date.now()) {
      challenge.consumedAt = new Date().toISOString();
      db.markDirty('auth_challenges');
      await db.commit();
      sendError(res, 400, 'OTP_EXPIRED', 'انتهت صلاحية رمز التحقق.', requestId);
      return true;
    }
    if (challenge.attempts >= challenge.maxAttempts) {
      sendError(res, 429, 'TOO_MANY_ATTEMPTS', 'تجاوزت الحد الأقصى للمحاولات.', requestId);
      return true;
    }

    const expected = sha256(`${emailHash}:email_verify:${otp}`);
    if (challenge.challengeHash !== expected) {
      challenge.attempts += 1;
      db.markDirty('auth_challenges');
      await db.commit();
      sendError(res, 400, 'INVALID_OTP', 'رمز التحقق غير صحيح.', requestId);
      return true;
    }

    challenge.consumedAt = new Date().toISOString();
    const user = db.list('users').find((u) => u.id === challenge.userId || u.email === email);
    if (!user) {
      sendError(res, 404, 'USER_NOT_FOUND', 'الحساب غير موجود.', requestId);
      return true;
    }

    user.emailVerified = true;
    user.accountState = 'active';
    user.updatedAt = new Date().toISOString();
    if (!db.list('user_identities').some((i) => i.userId === user.id && i.provider === 'email')) {
      db.list('user_identities').push({
        id: db.newId('ident'),
        userId: user.id,
        provider: 'email',
        providerSubject: email,
        verifiedAt: new Date().toISOString(),
        createdAt: new Date().toISOString(),
      });
      db.markDirty('user_identities');
    }
    db.markDirty('auth_challenges');
    db.markDirty('users');

    const tokens = issueSession({
      db,
      config,
      user,
      deviceName: body.deviceName || 'Android',
      platform: body.platform || 'android',
      publicKey: body.devicePublicKey || null,
    });
    logAudit(db, { actorUserId: user.id, action: 'auth.email_verified', targetType: 'user', targetId: user.id, requestId });
    await db.commit();

    sendJson(res, 200, { user: selfUser(user, db), ...tokens });
    return true;
  }

  // Resend verification or password reset OTP via Brevo
  if (method === 'POST' && (pathname === '/v1/auth/otp/resend' || pathname === '/v1/auth/password/forgot')) {
    const rl = rateLimiter.check(`otp:${clientIp}`, 10, 60_000);
    if (!rl.allowed) { sendError(res, 429, 'RATE_LIMITED', 'يرجى الانتظار قبل إعادة الإرسال.', requestId); return true; }

    const body = await readJsonBody(req);
    const email = sanitizeString(body.email, 254).toLowerCase();
    const purpose = pathname.endsWith('forgot') ? 'password_reset' : 'email_verify';
    if (!isValidEmail(email)) {
      sendError(res, 400, 'INVALID_EMAIL', 'يرجى إدخال بريد إلكتروني صحيح.', requestId);
      return true;
    }

    const user = db.list('users').find((u) => u.email === email && u.accountState !== 'deleted');
    if (!user) {
      sendJson(res, 202, { status: 'processed', message: 'إذا كان الحساب موجودًا فسيتم إرسال الرمز إليه.' });
      return true;
    }

    const { otp } = createEmailChallenge({ db, config, email, purpose, userId: user.id });
    logAudit(db, { actorUserId: user.id, action: `auth.${purpose}_requested`, targetType: 'user', targetId: user.id, requestId });
    await db.commit();

    const template = buildOtpEmailTemplate({ otp, purpose });
    const delivery = await sendBrevoEmail({ config, toEmail: email, toName: user.displayName, ...template });

    sendJson(res, 200, {
      status: delivery.sent ? 'sent' : delivery.reason,
      message: delivery.sent ? 'تم إرسال الرمز عبر البريد الإلكتروني.' : delivery.message,
      expiresInSec: Math.floor(config.otpTtlMs / 1000),
    });
    return true;
  }

  // Reset password using email OTP
  if (method === 'POST' && pathname === '/v1/auth/password/reset') {
    const body = await readJsonBody(req);
    const email = sanitizeString(body.email, 254).toLowerCase();
    const otp = sanitizeString(body.otp, 12);
    const newPassword = String(body.newPassword || '');
    if (newPassword.length < 8) {
      sendError(res, 400, 'WEAK_PASSWORD', 'كلمة المرور الجديدة يجب أن لا تقل عن 8 أحرف.', requestId);
      return true;
    }
    const emailHash = sha256(email);
    const challenge = db.list('auth_challenges').find((c) => c.destinationHash === emailHash && c.purpose === 'password_reset' && !c.consumedAt);
    if (!challenge || new Date(challenge.expiresAt).getTime() <= Date.now()) {
      sendError(res, 400, 'INVALID_OR_EXPIRED_OTP', 'رمز الاستعادة غير صالح أو منتهي.', requestId);
      return true;
    }
    if (challenge.attempts >= challenge.maxAttempts) {
      sendError(res, 429, 'TOO_MANY_ATTEMPTS', 'تجاوزت عدد المحاولات المسموح.', requestId);
      return true;
    }
    if (challenge.challengeHash !== sha256(`${emailHash}:password_reset:${otp}`)) {
      challenge.attempts += 1;
      db.markDirty('auth_challenges');
      await db.commit();
      sendError(res, 400, 'INVALID_OTP', 'رمز الاستعادة غير صحيح.', requestId);
      return true;
    }

    const user = db.list('users').find((u) => u.email === email && u.accountState !== 'deleted');
    if (!user) { sendError(res, 404, 'USER_NOT_FOUND', 'الحساب غير موجود.', requestId); return true; }

    challenge.consumedAt = new Date().toISOString();
    user.passwordHash = hashPassword(newPassword);
    user.updatedAt = new Date().toISOString();
    // Revoke all old sessions for security
    for (const s of db.list('sessions')) {
      if (s.userId === user.id && !s.revokedAt) s.revokedAt = new Date().toISOString();
    }
    db.markDirty('auth_challenges');
    db.markDirty('users');
    db.markDirty('sessions');
    logAudit(db, { actorUserId: user.id, action: 'auth.password_reset', targetType: 'user', targetId: user.id, requestId });
    await db.commit();

    wsHub.revokeDevice(user.id, null);
    sendJson(res, 200, { ok: true, message: 'تم تحديث كلمة المرور وتسجيل الخروج من الجلسات القديمة.' });
    return true;
  }

  // Login with Email + Password
  if (method === 'POST' && pathname === '/v1/auth/login') {
    const rl = rateLimiter.check(`login:${clientIp}`, 20, 60_000);
    if (!rl.allowed) { sendError(res, 429, 'RATE_LIMITED', 'محاولات كثيرة، حاول لاحقًا.', requestId); return true; }

    const body = await readJsonBody(req);
    const email = sanitizeString(body.email, 254).toLowerCase();
    const password = String(body.password || '');

    const user = db.list('users').find((u) => u.email === email && u.accountState !== 'deleted');
    if (!user || !verifyPassword(password, user.passwordHash)) {
      sendError(res, 401, 'INVALID_CREDENTIALS', 'بيانات الدخول غير صحيحة.', requestId);
      return true;
    }
    if (!user.emailVerified) {
      sendError(res, 403, 'EMAIL_NOT_VERIFIED', 'يرجى تأكيد بريدك الإلكتروني قبل تسجيل الدخول.', requestId);
      return true;
    }
    if (user.twoStepEnabled) {
      const pin = sanitizeString(body.twoStepPin || '', 20);
      if (!pin) {
        sendJson(res, 202, { status: 'two_step_required', message: 'أدخل رمز التحقق بخطوتين لإكمال الدخول.' });
        return true;
      }
      if (!verifyPassword(pin, user.twoStepPinHash)) {
        sendError(res, 401, 'INVALID_TWO_STEP_PIN', 'رمز التحقق بخطوتين غير صحيح.', requestId);
        return true;
      }
    }

    const tokens = issueSession({
      db,
      config,
      user,
      deviceName: body.deviceName || 'Android',
      platform: body.platform || 'android',
      publicKey: body.devicePublicKey || null,
    });
    logAudit(db, { actorUserId: user.id, action: 'auth.login', targetType: 'user', targetId: user.id, requestId });
    await db.commit();

    sendJson(res, 200, { user: selfUser(user, db), ...tokens });
    return true;
  }

  // Native Google OAuth Sign-In (verified server-side via GOOGLE_CLIENT_ID)
  if (method === 'POST' && pathname === '/v1/auth/google') {
    if (!db.isFlagEnabled('auth_google_oauth')) {
      sendError(res, 403, 'FEATURE_DISABLED', 'تسجيل الدخول بـ Google معطل حاليًا.', requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const verified = await verifyGoogleIdToken({ idToken: body.idToken, config });
    if (!verified.ok) {
      sendError(res, verified.code === 'GOOGLE_OAUTH_NOT_CONFIGURED' ? 503 : 401, verified.code, verified.message, requestId);
      return true;
    }

    let identity = db.list('user_identities').find((i) => i.provider === 'google' && i.providerSubject === verified.sub);
    let user = identity ? db.list('users').find((u) => u.id === identity.userId && u.accountState !== 'deleted') : null;

    if (!user && verified.email && verified.emailVerified) {
      const matched = db.list('users').find((u) => u.email === verified.email && u.accountState !== 'deleted');
      if (matched) {
        user = matched;
        db.list('user_identities').push({
          id: db.newId('ident'),
          userId: user.id,
          provider: 'google',
          providerSubject: verified.sub,
          verifiedAt: new Date().toISOString(),
          createdAt: new Date().toISOString(),
        });
        db.markDirty('user_identities');
      }
    }

    if (!user) {
      user = {
        id: db.newId('usr'),
        email: verified.email,
        username: null,
        displayName: sanitizeString(verified.name, 80) || 'مستخدم ديجيتال',
        bio: '',
        avatarMediaId: null,
        passwordHash: null,
        emailVerified: true,
        accountState: 'active',
        platformRole: db.list('users').length === 0 ? 'admin' : 'user',
        isBusiness: false,
        twoStepEnabled: false,
        twoStepPinHash: null,
        usernameKeyEnabled: false,
        termsAcceptedVersion: '1.0',
        termsAcceptedAt: new Date().toISOString(),
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        deletedAt: null,
      };
      db.list('users').push(user);
      db.list('user_identities').push({
        id: db.newId('ident'),
        userId: user.id,
        provider: 'google',
        providerSubject: verified.sub,
        verifiedAt: new Date().toISOString(),
        createdAt: new Date().toISOString(),
      });
      db.list('privacy_settings').push({
        userId: user.id,
        lastSeenVisibility: 'contacts',
        onlineVisibility: 'contacts',
        avatarVisibility: 'everyone',
        bioVisibility: 'contacts',
        statusVisibility: 'contacts',
        groupsAddPolicy: 'everyone',
        callsPolicy: 'everyone',
        readReceipts: true,
        typingIndicator: true,
        silenceUnknownCallers: false,
        strictProtectMode: false,
        defaultDisappearingHours: 0,
        updatedAt: new Date().toISOString(),
      });
      db.markDirty('users');
      db.markDirty('user_identities');
      db.markDirty('privacy_settings');
    }

    const tokens = issueSession({
      db,
      config,
      user,
      deviceName: body.deviceName || 'Android',
      platform: body.platform || 'android',
      publicKey: body.devicePublicKey || null,
    });
    logAudit(db, { actorUserId: user.id, action: 'auth.google_login', targetType: 'user', targetId: user.id, requestId });
    await db.commit();

    sendJson(res, 200, { user: selfUser(user, db), ...tokens });
    return true;
  }

  // Link Google account to authenticated email account
  if (method === 'POST' && pathname === '/v1/auth/google/link') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const verified = await verifyGoogleIdToken({ idToken: body.idToken, config });
    if (!verified.ok) {
      sendError(res, 401, verified.code, verified.message, requestId);
      return true;
    }
    if (verified.email && auth.user.email && verified.email !== auth.user.email && !verified.emailVerified) {
      sendError(res, 400, 'EMAIL_MISMATCH', 'بريد حساب Google غير موثق أو غير مطابق.', requestId);
      return true;
    }
    const existing = db.list('user_identities').find((i) => i.provider === 'google' && i.providerSubject === verified.sub);
    if (existing && existing.userId !== auth.user.id) {
      sendError(res, 409, 'GOOGLE_ALREADY_LINKED', 'حساب Google مرتبط بحساب آخر.', requestId);
      return true;
    }
    if (!existing) {
      db.list('user_identities').push({
        id: db.newId('ident'),
        userId: auth.user.id,
        provider: 'google',
        providerSubject: verified.sub,
        verifiedAt: new Date().toISOString(),
        createdAt: new Date().toISOString(),
      });
      db.markDirty('user_identities');
      logAudit(db, { actorUserId: auth.user.id, action: 'auth.google_linked', targetType: 'user', targetId: auth.user.id, requestId });
      await db.commit();
    }
    sendJson(res, 200, { ok: true, user: selfUser(auth.user, db) });
    return true;
  }

  // Refresh Access Token
  if (method === 'POST' && pathname === '/v1/auth/refresh') {
    const body = await readJsonBody(req);
    const claims = verifyJwt(body.refreshToken, config.jwtRefreshSecret);
    if (!claims || claims.type !== 'refresh') {
      sendError(res, 401, 'INVALID_REFRESH', 'رمز التجديد غير صالح أو منتهي.', requestId);
      return true;
    }
    const session = db.list('sessions').find((s) => s.id === claims.sid && !s.revokedAt);
    if (!session || session.refreshTokenHash !== sha256(claims.jti)) {
      sendError(res, 401, 'SESSION_REVOKED', 'تم إلغاء هذه الجلسة.', requestId);
      return true;
    }
    const user = db.list('users').find((u) => u.id === session.userId && u.accountState !== 'deleted');
    if (!user) { sendError(res, 401, 'USER_NOT_FOUND', 'الحساب غير موجود.', requestId); return true; }

    const newRefreshRaw = generateToken(32);
    session.refreshTokenHash = sha256(newRefreshRaw);
    session.lastSeenAt = new Date().toISOString();
    session.expiresAt = new Date(Date.now() + config.refreshTokenTtlSec * 1000).toISOString();
    db.markDirty('sessions');
    await db.commit();

    const accessToken = signJwt({ sub: user.id, sid: session.id, did: session.deviceId, type: 'access' }, config.jwtAccessSecret, config.accessTokenTtlSec);
    const refreshToken = signJwt({ sub: user.id, sid: session.id, jti: newRefreshRaw, type: 'refresh' }, config.jwtRefreshSecret, config.refreshTokenTtlSec);
    sendJson(res, 200, { accessToken, refreshToken, expiresInSec: config.accessTokenTtlSec });
    return true;
  }

  // Logout & Logout-All
  if (method === 'POST' && pathname === '/v1/auth/logout') {
    const auth = requireAuth(req, db, config);
    if (auth) {
      auth.session.revokedAt = new Date().toISOString();
      db.markDirty('sessions');
      await db.commit();
      wsHub.revokeDevice(auth.user.id, auth.deviceId);
    }
    sendJson(res, 200, { ok: true });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/auth/logout-all') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    for (const s of db.list('sessions')) {
      if (s.userId === auth.user.id && !s.revokedAt) s.revokedAt = new Date().toISOString();
    }
    db.markDirty('sessions');
    await db.commit();
    wsHub.revokeDevice(auth.user.id, null);
    sendJson(res, 200, { ok: true });
    return true;
  }

  // Two-step verification PIN
  if (method === 'POST' && pathname === '/v1/auth/two-step/enable') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const pin = String(body.pin || '');
    if (pin.length < 6) {
      sendError(res, 400, 'INVALID_PIN', 'رمز التحقق بخطوتين يجب أن يتكون من 6 خانات على الأقل.', requestId);
      return true;
    }
    auth.user.twoStepEnabled = true;
    auth.user.twoStepPinHash = hashPassword(pin);
    db.markDirty('users');
    logAudit(db, { actorUserId: auth.user.id, action: 'security.two_step_enabled', targetType: 'user', targetId: auth.user.id, requestId });
    await db.commit();
    sendJson(res, 200, { ok: true, twoStepEnabled: true });
    return true;
  }

  // Me & Profile & Privacy
  if (method === 'GET' && pathname === '/v1/me') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    sendJson(res, 200, { user: selfUser(auth.user, db) });
    return true;
  }

  if (method === 'PATCH' && pathname === '/v1/me') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    if (body.displayName !== undefined) auth.user.displayName = sanitizeString(body.displayName, 80) || auth.user.displayName;
    if (body.bio !== undefined) auth.user.bio = sanitizeString(body.bio, 240);
    if (body.avatarMediaId !== undefined) auth.user.avatarMediaId = body.avatarMediaId ? String(body.avatarMediaId) : null;
    if (body.usernameKeyEnabled !== undefined) auth.user.usernameKeyEnabled = Boolean(body.usernameKeyEnabled);
    if (body.username !== undefined) {
      const nextUsername = body.username ? sanitizeString(body.username, 32).toLowerCase() : null;
      if (nextUsername && !isValidUsername(nextUsername)) {
        sendError(res, 400, 'INVALID_USERNAME', 'صيغة اسم المستخدم غير صالحة.', requestId);
        return true;
      }
      if (nextUsername && db.list('users').some((u) => u.username === nextUsername && u.id !== auth.user.id)) {
        sendError(res, 409, 'USERNAME_TAKEN', 'اسم المستخدم محجوز.', requestId);
        return true;
      }
      auth.user.username = nextUsername;
    }
    auth.user.updatedAt = new Date().toISOString();
    db.markDirty('users');
    await db.commit();
    sendJson(res, 200, { user: selfUser(auth.user, db) });
    return true;
  }

  if (method === 'GET' && pathname === '/v1/me/privacy') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const privacy = db.list('privacy_settings').find((p) => p.userId === auth.user.id) || {};
    sendJson(res, 200, { privacy });
    return true;
  }

  if (method === 'PATCH' && pathname === '/v1/me/privacy') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    let privacy = db.list('privacy_settings').find((p) => p.userId === auth.user.id);
    if (!privacy) {
      privacy = { userId: auth.user.id };
      db.list('privacy_settings').push(privacy);
    }
    const allowed = [
      'lastSeenVisibility', 'onlineVisibility', 'avatarVisibility', 'bioVisibility',
      'statusVisibility', 'groupsAddPolicy', 'callsPolicy', 'readReceipts',
      'typingIndicator', 'silenceUnknownCallers', 'strictProtectMode', 'defaultDisappearingHours',
    ];
    for (const k of allowed) {
      if (body[k] !== undefined) privacy[k] = body[k];
    }
    privacy.updatedAt = new Date().toISOString();
    db.markDirty('privacy_settings');
    await db.commit();
    sendJson(res, 200, { privacy });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/me/export') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const exportBundle = {
      exportedAt: new Date().toISOString(),
      account: selfUser(auth.user, db),
      devices: db.list('devices').filter((d) => d.userId === auth.user.id),
      contacts: db.list('contacts').filter((c) => c.ownerUserId === auth.user.id),
      blocks: db.list('blocks').filter((b) => b.blockerUserId === auth.user.id),
      conversationsCount: db.list('conversation_members').filter((m) => m.userId === auth.user.id).length,
      note: 'لا يشمل هذا التصدير مفاتيح التشفير الخاصة المحفوظة داخل جهازك.',
    };
    logAudit(db, { actorUserId: auth.user.id, action: 'account.data_exported', targetType: 'user', targetId: auth.user.id, requestId });
    await db.commit();
    sendJson(res, 200, exportBundle);
    return true;
  }

  if (method === 'DELETE' && pathname === '/v1/me') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    auth.user.accountState = 'deleted';
    auth.user.deletedAt = new Date().toISOString();
    auth.user.email = null;
    auth.user.username = null;
    auth.user.displayName = 'حساب محذوف';
    for (const s of db.list('sessions')) {
      if (s.userId === auth.user.id) s.revokedAt = new Date().toISOString();
    }
    db.markDirty('users');
    db.markDirty('sessions');
    logAudit(db, { actorUserId: auth.user.id, action: 'account.deleted', targetType: 'user', targetId: auth.user.id, requestId });
    await db.commit();
    wsHub.revokeDevice(auth.user.id, null);
    sendJson(res, 200, { ok: true });
    return true;
  }

  // Publish public E2EE key bundle (never stores private keys!)
  if (method === 'POST' && pathname === '/v1/keys/publish') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const pubKey = String(body.publicKey || '').trim();
    if (!pubKey || pubKey.length < 32) {
      sendError(res, 400, 'INVALID_PUBLIC_KEY', 'المفتاح العام غير صالح.', requestId);
      return true;
    }
    const existing = db.list('user_keys').find((k) => k.userId === auth.user.id && k.deviceId === auth.deviceId && !k.revokedAt);
    if (existing) {
      existing.publicKey = pubKey;
      existing.fingerprint = sha256(pubKey).slice(0, 24).toUpperCase();
      existing.rotatedAt = new Date().toISOString();
      existing.keyVersion += 1;
    } else {
      db.list('user_keys').push({
        id: db.newId('key'),
        userId: auth.user.id,
        deviceId: auth.deviceId,
        keyType: sanitizeString(body.keyType || 'ECDH-P256', 40),
        publicKey: pubKey,
        fingerprint: sha256(pubKey).slice(0, 24).toUpperCase(),
        keyVersion: 1,
        createdAt: new Date().toISOString(),
        rotatedAt: null,
        revokedAt: null,
      });
    }
    db.markDirty('user_keys');
    await db.commit();
    sendJson(res, 200, { ok: true, fingerprint: sha256(pubKey).slice(0, 24).toUpperCase() });
    return true;
  }

  const keyParams = matchRoute('/v1/users/:userId/keys', pathname);
  if (method === 'GET' && keyParams) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const keys = db.list('user_keys').filter((k) => k.userId === keyParams.userId && !k.revokedAt);
    sendJson(res, 200, { keys });
    return true;
  }

  // Search users (respecting username/privacy)
  if (method === 'GET' && pathname === '/v1/users/search') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const q = sanitizeString(url.searchParams.get('q') || '', 64).toLowerCase();
    if (q.length < 2) { sendJson(res, 200, { users: [] }); return true; }
    const matches = db.list('users')
      .filter((u) => u.accountState === 'active' && u.id !== auth.user.id)
      .filter((u) => (u.username && u.username.includes(q)) || (u.displayName && u.displayName.toLowerCase().includes(q)))
      .slice(0, 25)
      .map(publicUser);
    sendJson(res, 200, { users: matches });
    return true;
  }

  // Devices
  if (method === 'GET' && pathname === '/v1/devices') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const devices = db.list('devices').filter((d) => d.userId === auth.user.id && !d.revokedAt);
    sendJson(res, 200, { devices, currentDeviceId: auth.deviceId });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/devices/link/start') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const linkCode = generateOtp(8);
    const challenge = {
      id: db.newId('lnk'),
      userId: auth.user.id,
      destinationHash: sha256(auth.user.id),
      challengeHash: sha256(linkCode),
      purpose: 'device_link',
      attempts: 0,
      maxAttempts: 3,
      expiresAt: new Date(Date.now() + 5 * 60 * 1000).toISOString(),
      consumedAt: null,
    };
    db.list('auth_challenges').push(challenge);
    db.markDirty('auth_challenges');
    await db.commit();
    sendJson(res, 201, { linkToken: linkCode, expiresInSec: 300, qrPayload: `digitalchat://link?u=${auth.user.id}&c=${linkCode}` });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/devices/logout-others') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    for (const d of db.list('devices')) {
      if (d.userId === auth.user.id && d.id !== auth.deviceId && !d.revokedAt) {
        d.revokedAt = new Date().toISOString();
        wsHub.revokeDevice(auth.user.id, d.id);
      }
    }
    for (const s of db.list('sessions')) {
      if (s.userId === auth.user.id && s.id !== auth.session.id && !s.revokedAt) s.revokedAt = new Date().toISOString();
    }
    db.markDirty('devices');
    db.markDirty('sessions');
    await db.commit();
    sendJson(res, 200, { ok: true });
    return true;
  }

  const devParams = matchRoute('/v1/devices/:deviceId', pathname);
  if (method === 'DELETE' && devParams) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const device = db.list('devices').find((d) => d.id === devParams.deviceId && d.userId === auth.user.id);
    if (!device) { sendError(res, 404, 'DEVICE_NOT_FOUND', 'الجهاز غير موجود.', requestId); return true; }
    device.revokedAt = new Date().toISOString();
    for (const s of db.list('sessions')) {
      if (s.deviceId === device.id) s.revokedAt = new Date().toISOString();
    }
    db.markDirty('devices');
    db.markDirty('sessions');
    await db.commit();
    wsHub.revokeDevice(auth.user.id, device.id);
    sendJson(res, 200, { ok: true });
    return true;
  }

  // Contacts, Blocks, Reports
  if (method === 'GET' && pathname === '/v1/contacts') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const items = db.list('contacts')
      .filter((c) => c.ownerUserId === auth.user.id)
      .map((c) => {
        const u = db.list('users').find((x) => x.id === c.contactUserId);
        return { ...c, user: u ? publicUser(u) : null };
      });
    sendJson(res, 200, { contacts: items });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/contacts') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const target = db.list('users').find((u) => (u.id === body.contactUserId || (body.username && u.username === body.username.toLowerCase())) && u.accountState === 'active');
    if (!target) { sendError(res, 404, 'USER_NOT_FOUND', 'لم يتم العثور على المستخدم.', requestId); return true; }
    let contact = db.list('contacts').find((c) => c.ownerUserId === auth.user.id && c.contactUserId === target.id);
    if (!contact) {
      contact = {
        id: db.newId('cnt'),
        ownerUserId: auth.user.id,
        contactUserId: target.id,
        localAlias: sanitizeString(body.localAlias || target.displayName, 80),
        favorite: Boolean(body.favorite),
        createdAt: new Date().toISOString(),
      };
      db.list('contacts').push(contact);
      db.markDirty('contacts');
      await db.commit();
    }
    sendJson(res, 201, { contact: { ...contact, user: publicUser(target) } });
    return true;
  }

  if (method === 'GET' && pathname === '/v1/blocks') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const blocks = db.list('blocks')
      .filter((b) => b.blockerUserId === auth.user.id)
      .map((b) => {
        const u = db.list('users').find((x) => x.id === b.blockedUserId);
        return { ...b, user: u ? publicUser(u) : null };
      });
    sendJson(res, 200, { blocks });
    return true;
  }

  const blkParams = matchRoute('/v1/blocks/:userId', pathname);
  if (blkParams && (method === 'POST' || method === 'DELETE')) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    if (method === 'POST') {
      if (!db.list('blocks').some((b) => b.blockerUserId === auth.user.id && b.blockedUserId === blkParams.userId)) {
        db.list('blocks').push({
          id: db.newId('blk'),
          blockerUserId: auth.user.id,
          blockedUserId: blkParams.userId,
          createdAt: new Date().toISOString(),
        });
        db.markDirty('blocks');
        await db.commit();
      }
      sendJson(res, 200, { ok: true, blocked: true });
    } else {
      const idx = db.list('blocks').findIndex((b) => b.blockerUserId === auth.user.id && b.blockedUserId === blkParams.userId);
      if (idx >= 0) {
        db.list('blocks').splice(idx, 1);
        db.markDirty('blocks');
        await db.commit();
      }
      sendJson(res, 200, { ok: true, blocked: false });
    }
    return true;
  }

  if (method === 'POST' && pathname === '/v1/reports') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const report = {
      id: db.newId('rpt'),
      reporterUserId: auth.user.id,
      targetType: sanitizeString(body.targetType || 'user', 30),
      targetId: sanitizeString(body.targetId, 80),
      reasonCode: sanitizeString(body.reasonCode || 'spam', 40),
      details: sanitizeString(body.details || '', 500),
      evidenceRef: body.evidenceRef ? sanitizeString(body.evidenceRef, 120) : null,
      status: 'open',
      createdAt: new Date().toISOString(),
      reviewedAt: null,
    };
    db.list('reports').push(report);
    db.markDirty('reports');
    logAudit(db, { actorUserId: auth.user.id, action: 'safety.report_created', targetType: report.targetType, targetId: report.targetId, requestId });
    await db.commit();
    sendJson(res, 201, { report });
    return true;
  }

  return false;
}
