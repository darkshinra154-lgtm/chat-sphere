// Verifies Google ID Tokens issued by Android Credential Manager or Web OAuth 2.0
// using Google's official tokeninfo endpoint against server-side GOOGLE_CLIENT_ID.
export async function verifyGoogleIdToken({ idToken, config }) {
  if (!config.googleClientId) {
    return {
      ok: false,
      code: 'GOOGLE_OAUTH_NOT_CONFIGURED',
      message: 'معرّف Google OAuth Client ID غير مضبوط على الخادم (GOOGLE_CLIENT_ID).',
    };
  }
  if (!idToken || typeof idToken !== 'string' || idToken.length < 40) {
    return {
      ok: false,
      code: 'INVALID_ID_TOKEN',
      message: 'رمز هوية Google غير صالح.',
    };
  }

  try {
    const url = `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`;
    const res = await fetch(url);
    if (!res.ok) {
      return { ok: false, code: 'GOOGLE_TOKEN_REJECTED', message: 'تعذر التحقق من رمز Google.' };
    }
    const info = await res.json();
    const validIssuer = info.iss === 'https://accounts.google.com' || info.iss === 'accounts.google.com';
    const validAud = info.aud === config.googleClientId;
    const notExpired = Number(info.exp) > Math.floor(Date.now() / 1000);
    const emailVerified = info.email_verified === 'true' || info.email_verified === true;

    if (!validIssuer || !validAud || !notExpired) {
      return { ok: false, code: 'GOOGLE_CLAIMS_MISMATCH', message: 'بيانات توثيق Google غير مطابقة للخادم.' };
    }

    return {
      ok: true,
      sub: String(info.sub),
      email: String(info.email || '').toLowerCase(),
      emailVerified,
      name: String(info.name || info.email || 'User'),
      picture: info.picture ? String(info.picture) : null,
    };
  } catch {
    return { ok: false, code: 'GOOGLE_VERIFY_UNAVAILABLE', message: 'تعذر الاتصال بخادم التحقق من Google.' };
  }
}
