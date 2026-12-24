import fs from 'node:fs';
import path from 'node:path';
import { readBody, readJsonBody, requireAdmin, requireAuth, sendError, sendJson, publicUser } from '../httpUtils.mjs';
import { hashPassword, isSafeHttpUrl, logAudit, safeResolveInside, sanitizeString, sha256, signJwt, verifyPassword } from '../security.mjs';

export async function handleExtensionRoutes({ req, res, pathname, method, db, config, wsHub, requestId }) {
  // ===== BUSINESS TOOLS =====
  if (method === 'GET' && pathname === '/v1/business/profile') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const profile = db.list('business_profiles').find((b) => b.ownerUserId === auth.user.id) || null;
    const catalog = profile ? db.list('catalog_items').filter((i) => i.businessId === profile.id) : [];
    const quickReplies = profile ? db.list('quick_replies').filter((q) => q.businessId === profile.id) : [];
    const agents = profile ? db.list('business_agents').filter((a) => a.businessId === profile.id) : [];
    sendJson(res, 200, { profile, catalog, quickReplies, agents });
    return true;
  }

  if (method === 'PATCH' && pathname === '/v1/business/profile') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    let profile = db.list('business_profiles').find((b) => b.ownerUserId === auth.user.id);
    if (!profile) {
      profile = { id: db.newId('biz'), ownerUserId: auth.user.id, createdAt: new Date().toISOString() };
      db.list('business_profiles').push(profile);
      auth.user.isBusiness = true;
      db.markDirty('users');
    }
    profile.name = sanitizeString(body.name || profile.name || auth.user.displayName, 100);
    profile.category = sanitizeString(body.category || profile.category || 'خدمات', 60);
    profile.description = sanitizeString(body.description || profile.description || '', 500);
    profile.address = sanitizeString(body.address || profile.address || '', 200);
    profile.hours = sanitizeString(body.hours || profile.hours || '', 120);
    profile.website = body.website && isSafeHttpUrl(body.website) ? body.website : (profile.website || '');
    profile.greetingMessage = sanitizeString(body.greetingMessage || profile.greetingMessage || '', 400);
    profile.awayMessage = sanitizeString(body.awayMessage || profile.awayMessage || '', 400);
    profile.updatedAt = new Date().toISOString();
    db.markDirty('business_profiles');
    await db.commit();
    sendJson(res, 200, { profile });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/business/catalog/items') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    let profile = db.list('business_profiles').find((b) => b.ownerUserId === auth.user.id);
    if (!profile) {
      profile = { id: db.newId('biz'), ownerUserId: auth.user.id, name: auth.user.displayName, category: 'عام', createdAt: new Date().toISOString() };
      db.list('business_profiles').push(profile);
      db.markDirty('business_profiles');
    }
    const item = {
      id: db.newId('prd'),
      businessId: profile.id,
      name: sanitizeString(body.name, 120),
      description: sanitizeString(body.description || '', 500),
      priceAmount: Math.max(0, Number(body.priceAmount || 0)),
      currency: sanitizeString(body.currency || 'USD', 8),
      sku: sanitizeString(body.sku || '', 40),
      approvalState: 'active',
      createdAt: new Date().toISOString(),
    };
    if (!item.name) { sendError(res, 400, 'NAME_REQUIRED', 'اسم المنتج مطلوب.', requestId); return true; }
    db.list('catalog_items').push(item);
    db.markDirty('catalog_items');
    await db.commit();
    sendJson(res, 201, { item });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/business/quick-replies') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const profile = db.list('business_profiles').find((b) => b.ownerUserId === auth.user.id);
    if (!profile) { sendError(res, 400, 'NO_BUSINESS_PROFILE', 'أنشئ الملف التجاري أولًا.', requestId); return true; }
    const maxQr = db.getFlags().business_tools?.config?.maxQuickReplies || 50;
    const existing = db.list('quick_replies').filter((q) => q.businessId === profile.id);
    if (existing.length >= maxQr) {
      sendError(res, 400, 'LIMIT_REACHED', `الحد الأقصى للردود السريعة هو ${maxQr}.`, requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const shortcut = sanitizeString(body.shortcut || '', 30).replace(/^\/+/, '');
    const content = sanitizeString(body.content || '', 1000);
    if (!shortcut || !content) { sendError(res, 400, 'INVALID_QUICK_REPLY', 'الاختصار والنص مطلوبان.', requestId); return true; }
    const qr = { id: db.newId('qkr'), businessId: profile.id, shortcut: `/${shortcut}`, content, createdAt: new Date().toISOString() };
    db.list('quick_replies').push(qr);
    db.markDirty('quick_replies');
    await db.commit();
    sendJson(res, 201, { quickReply: qr });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/business/carts') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const items = Array.isArray(body.items) ? body.items : [];
    const total = items.reduce((sum, it) => sum + Math.max(0, Number(it.price || 0)) * Math.max(1, Number(it.qty || 1)), 0);
    const cart = {
      id: db.newId('crt'),
      customerUserId: auth.user.id,
      businessId: sanitizeString(body.businessId || '', 60),
      items,
      total,
      note: sanitizeString(body.note || '', 300),
      status: 'inquiry_sent',
      createdAt: new Date().toISOString(),
    };
    db.list('carts').push(cart);
    db.markDirty('carts');
    await db.commit();
    sendJson(res, 201, { cart });
    return true;
  }

  // ===== PARENTAL CONTROLS =====
  if (method === 'GET' && pathname === '/v1/parental/links') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const links = db.list('parental_links').filter((l) => l.parentUserId === auth.user.id || l.childUserId === auth.user.id).map((l) => ({
      id: l.id,
      parentUserId: l.parentUserId,
      childUserId: l.childUserId,
      controls: l.controls,
      pinConfigured: Boolean(l.pinHash),
      createdAt: l.createdAt,
    }));
    const alerts = db.list('parental_alerts').filter((a) => a.parentUserId === auth.user.id).slice(-30);
    sendJson(res, 200, { links, alerts });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/parental/controls') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    let link = db.list('parental_links').find((l) => l.parentUserId === auth.user.id);
    if (!link) {
      link = {
        id: db.newId('prl'),
        parentUserId: auth.user.id,
        childUserId: sanitizeString(body.childUserId || '', 60) || null,
        pinHash: null,
        controls: {
          allowStrangerMessages: false,
          allowGroupAddsFromUnknown: false,
          allowChannelsDiscovery: false,
          allowAiAssistant: false,
          notifyMetadataEventsOnly: true, // Never expose private chat text!
        },
        createdAt: new Date().toISOString(),
      };
      db.list('parental_links').push(link);
    }
    if (body.pin && String(body.pin).length >= 4) {
      link.pinHash = hashPassword(String(body.pin));
    }
    if (body.controls && typeof body.controls === 'object') {
      link.controls = { ...link.controls, ...body.controls, notifyMetadataEventsOnly: true };
    }
    link.updatedAt = new Date().toISOString();
    db.markDirty('parental_links');
    await db.commit();
    sendJson(res, 200, { link: { id: link.id, controls: link.controls, pinConfigured: Boolean(link.pinHash) } });
    return true;
  }

  // ===== INTEROPERABILITY OPT-IN =====
  if (method === 'GET' && pathname === '/v1/interop/status') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const conn = db.list('interop_connections').filter((c) => c.userId === auth.user.id);
    sendJson(res, 200, { enabledByServer: db.isFlagEnabled('interop_bridge'), connections: conn });
    return true;
  }

  // ===== ENCRYPTED BACKUP METADATA (ciphertext stored as blob only) =====
  if (method === 'POST' && pathname === '/v1/backups/encrypted') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const entry = {
      id: db.newId('bkp'),
      userId: auth.user.id,
      mediaId: sanitizeString(body.mediaId || '', 80),
      keyHint: sanitizeString(body.keyHint || '', 40),
      ciphertextChecksum: sanitizeString(body.checksum || '', 120),
      byteSize: Number(body.byteSize || 0),
      createdAt: new Date().toISOString(),
    };
    db.list('encrypted_backups').push(entry);
    db.markDirty('encrypted_backups');
    logAudit(db, { actorUserId: auth.user.id, action: 'backup.encrypted_saved', targetType: 'backup', targetId: entry.id, requestId });
    await db.commit();
    sendJson(res, 201, { backup: entry });
    return true;
  }

  if (method === 'GET' && pathname === '/v1/backups/encrypted') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const list = db.list('encrypted_backups').filter((b) => b.userId === auth.user.id);
    sendJson(res, 200, { backups: list });
    return true;
  }

  // ===== PUBLIC APK RELEASES (for web portal download page) =====
  if (method === 'GET' && pathname === '/v1/releases') {
    const releases = db.list('app_releases').sort((a, b) => (b.versionCode || 0) - (a.versionCode || 0));
    sendJson(res, 200, { releases, latest: releases[0] || null });
    return true;
  }

  const dlApkMatch = /^\/v1\/releases\/([^/]+)\/download$/.exec(pathname);
  if (method === 'GET' && dlApkMatch) {
    const rel = db.list('app_releases').find((r) => r.id === dlApkMatch[1]);
    if (!rel || !rel.storageKey) { sendError(res, 404, 'RELEASE_NOT_FOUND', 'الإصدار غير متوفر للتحميل.', requestId); return true; }
    const filePath = safeResolveInside(config.storageDir, rel.storageKey);
    if (!fs.existsSync(filePath)) { sendError(res, 404, 'APK_FILE_MISSING', 'ملف APK غير موجود على الخادم.', requestId); return true; }
    const stat = fs.statSync(filePath);
    res.writeHead(200, {
      'content-type': 'application/vnd.android.package-archive',
      'content-length': stat.size,
      'content-disposition': `attachment; filename="digital-v${rel.versionName.replace(/[^a-zA-Z0-9._-]/g, '')}.apk"`,
      'x-content-type-options': 'nosniff',
    });
    fs.createReadStream(filePath).pipe(res);
    return true;
  }

  // ===== PROTECTED ADMIN CONSOLE =====
  if (method === 'GET' && pathname === '/v1/admin/bootstrap-status') {
    const hasEnvPasscode = Boolean(config.adminBootstrapPasscode);
    const hasClaimedHash = Boolean(db.getMeta().adminCredentialHash);
    sendJson(res, 200, { needsSetup: !hasEnvPasscode && !hasClaimedHash, envManaged: hasEnvPasscode });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/admin/setup') {
    if (config.adminBootstrapPasscode) {
      sendError(res, 403, 'ENV_MANAGED', 'كلمة مرور الإدارة مُدارة عبر متغير البيئة ADMIN_BOOTSTRAP_PASSCODE.', requestId);
      return true;
    }
    const meta = db.getMeta();
    if (meta.adminCredentialHash) {
      sendError(res, 409, 'ALREADY_INITIALIZED', 'تم إعداد كلمة مرور الإدارة بالفعل.', requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const passcode = String(body.passcode || '');
    if (passcode.length < 10) {
      sendError(res, 400, 'WEAK_PASSCODE', 'يجب أن لا تقل كلمة مرور الإدارة عن 10 أحرف.', requestId);
      return true;
    }
    meta.adminCredentialHash = hashPassword(passcode);
    meta.adminClaimedAt = new Date().toISOString();
    db.markDirty('meta');
    logAudit(db, { action: 'admin.bootstrap_claimed', targetType: 'system', requestId });
    await db.commit();

    const adminToken = signJwt({ sub: 'admin_console', type: 'admin_session' }, config.jwtAccessSecret, 60 * 60 * 4);
    sendJson(res, 201, { ok: true, adminToken });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/admin/login') {
    const body = await readJsonBody(req);
    const passcode = String(body.passcode || '');
    const meta = db.getMeta();
    let valid = false;
    if (config.adminBootstrapPasscode) {
      valid = passcode === config.adminBootstrapPasscode;
    } else if (meta.adminCredentialHash) {
      valid = verifyPassword(passcode, meta.adminCredentialHash);
    }
    if (!valid) {
      sendError(res, 401, 'INVALID_ADMIN_PASSCODE', 'رمز دخول الإدارة غير صحيح.', requestId);
      return true;
    }
    const adminToken = signJwt({ sub: 'admin_console', type: 'admin_session' }, config.jwtAccessSecret, 60 * 60 * 4);
    logAudit(db, { action: 'admin.login', targetType: 'system', requestId });
    await db.commit();
    sendJson(res, 200, { ok: true, adminToken });
    return true;
  }

  if (pathname.startsWith('/v1/admin/')) {
    const admin = requireAdmin(req, db, config);
    if (!admin) { sendError(res, 401, 'ADMIN_UNAUTHORIZED', 'يلزم تسجيل الدخول كمدير منصة.', requestId); return true; }

    if (method === 'GET' && pathname === '/v1/admin/overview') {
      sendJson(res, 200, {
        stats: db.getStats(),
        activeWebSockets: wsHub.getActiveConnectionsCount(),
        integrations: {
          brevoEmailConfigured: Boolean(config.brevoApiKey && config.brevoSenderEmail),
          googleOAuthConfigured: Boolean(config.googleClientId),
          turnConfigured: config.turnUrls.length > 0,
          sfuConfigured: Boolean(config.sfuUrl),
          metaCloudApiConfigured: Boolean(config.metaWaAccessToken && config.metaWaPhoneNumberId),
          usesEphemeralJwtSecrets: config.usesEphemeralSecrets,
        },
        users: db.list('users').slice(-50).map(publicUser),
        reports: db.list('reports').slice(-50).reverse(),
        flags: db.getFlags(),
        releases: db.list('app_releases').sort((a, b) => (b.versionCode || 0) - (a.versionCode || 0)),
        auditLogs: db.list('audit_events').slice(-50).reverse(),
      });
      return true;
    }

    if (method === 'PATCH' && pathname === '/v1/admin/flags') {
      const body = await readJsonBody(req);
      const key = sanitizeString(body.key || '', 60);
      const flags = db.getFlags();
      if (!flags[key]) { sendError(res, 404, 'FLAG_NOT_FOUND', 'الميزة غير موجودة.', requestId); return true; }
      if (body.enabled !== undefined) flags[key].enabled = Boolean(body.enabled);
      if (body.config && typeof body.config === 'object') flags[key].config = { ...flags[key].config, ...body.config };
      flags[key].updatedAt = new Date().toISOString();
      db.markDirty('feature_flags');
      logAudit(db, { actorUserId: admin.user.id, action: 'admin.flag_updated', targetType: 'feature_flag', targetId: key, metadata: { enabled: flags[key].enabled }, requestId });
      await db.commit();
      sendJson(res, 200, { flag: flags[key] });
      return true;
    }

    if (method === 'POST' && pathname === '/v1/admin/backup') {
      const backup = db.createSnapshotBackup('admin');
      logAudit(db, { actorUserId: admin.user.id, action: 'admin.backup_created', targetType: 'system', requestId });
      await db.commit();
      sendJson(res, 201, { ok: true, backup });
      return true;
    }

    const rptResolve = /^\/v1\/admin\/reports\/([^/]+)$/.exec(pathname);
    if (method === 'PATCH' && rptResolve) {
      const body = await readJsonBody(req);
      const report = db.list('reports').find((r) => r.id === rptResolve[1]);
      if (!report) { sendError(res, 404, 'REPORT_NOT_FOUND', 'البلاغ غير موجود.', requestId); return true; }
      report.status = ['open', 'reviewing', 'resolved', 'dismissed'].includes(body.status) ? body.status : report.status;
      report.reviewedAt = new Date().toISOString();
      db.markDirty('reports');
      logAudit(db, { actorUserId: admin.user.id, action: 'admin.report_updated', targetType: 'report', targetId: report.id, metadata: { status: report.status }, requestId });
      await db.commit();
      sendJson(res, 200, { report });
      return true;
    }

    // Upload a new APK release metadata + optional base64 binary
    if (method === 'POST' && pathname === '/v1/admin/releases') {
      const body = await readJsonBody(req, 120 * 1024 * 1024);
      const versionName = sanitizeString(body.versionName || '1.0.0', 24);
      const versionCode = Number(body.versionCode || 1);
      const changelog = sanitizeString(body.changelog || '', 4000);
      const relId = db.newId('rel');
      let storageKey = null;
      let byteSize = Number(body.byteSize || 0);
      let checksum = null;

      if (body.apkBase64 && typeof body.apkBase64 === 'string') {
        const buf = Buffer.from(body.apkBase64, 'base64');
        storageKey = `releases/${relId}.apk`;
        const dest = safeResolveInside(config.storageDir, storageKey);
        fs.mkdirSync(path.dirname(dest), { recursive: true });
        fs.writeFileSync(dest, buf);
        byteSize = buf.length;
        checksum = sha256(buf);
      }

      const release = {
        id: relId,
        versionName,
        versionCode,
        changelog,
        releasedAt: new Date().toISOString(),
        byteSize,
        checksum,
        storageKey,
        downloadUrl: storageKey ? `${config.publicBaseUrl}/v1/releases/${relId}/download` : null,
      };
      db.list('app_releases').push(release);
      db.markDirty('app_releases');
      logAudit(db, { actorUserId: admin.user.id, action: 'admin.release_published', targetType: 'release', targetId: relId, metadata: { versionName }, requestId });
      await db.commit();
      sendJson(res, 201, { release });
      return true;
    }
  }

  return false;
}
