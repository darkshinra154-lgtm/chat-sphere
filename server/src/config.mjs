import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT_DIR = path.resolve(__dirname, '..');

function loadDotEnv() {
  const envPath = path.join(ROOT_DIR, '.env');
  if (!fs.existsSync(envPath)) return;
  const raw = fs.readFileSync(envPath, 'utf8');
  for (const line of raw.split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const eqIdx = trimmed.indexOf('=');
    if (eqIdx <= 0) continue;
    const key = trimmed.slice(0, eqIdx).trim();
    let val = trimmed.slice(eqIdx + 1).trim();
    if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
      val = val.slice(1, -1);
    }
    if (process.env[key] === undefined) {
      process.env[key] = val;
    }
  }
}

loadDotEnv();

function resolveDir(envVal, fallback) {
  const target = envVal && envVal.trim() ? envVal.trim() : fallback;
  return path.isAbsolute(target) ? target : path.resolve(ROOT_DIR, target);
}

const ephemeralAccess = crypto.randomBytes(32).toString('hex');
const ephemeralRefresh = crypto.randomBytes(32).toString('hex');
const ephemeralSignedUrl = crypto.randomBytes(32).toString('hex');

export function createConfig(overrides = {}) {
  const dataDir = resolveDir(overrides.dataDir || process.env.DATA_DIR, './data');
  const storageDir = resolveDir(overrides.storageDir || process.env.STORAGE_DIR, './storage');
  const backupDir = resolveDir(overrides.backupDir || process.env.BACKUP_DIR, './backups');
  const webDir = resolveDir(overrides.webDir || process.env.WEB_DIR, '../web');

  const accessSecret = overrides.jwtAccessSecret || process.env.JWT_ACCESS_SECRET || ephemeralAccess;
  const refreshSecret = overrides.jwtRefreshSecret || process.env.JWT_REFRESH_SECRET || ephemeralRefresh;
  const signedUrlSecret = overrides.signedUrlSecret || process.env.SIGNED_URL_SECRET || ephemeralSignedUrl;

  const ngrokDomain = (overrides.ngrokDomain ?? process.env.NGROK_DOMAIN ?? '')
    .trim()
    .replace(/^https?:\/\//i, '')
    .replace(/\/+$/, '');
  const ngrokAuthToken = (overrides.ngrokAuthToken ?? process.env.NGROK_AUTHTOKEN ?? '').trim();
  const ngrokEnabled =
    overrides.ngrokEnabled ??
    (process.env.NGROK_ENABLED === 'true' ||
      process.argv.includes('--tunnel') ||
      (process.env.NGROK_ENABLED !== 'false' && Boolean(ngrokAuthToken)));

  const allowedOrigins = (overrides.allowedOrigins || process.env.ALLOWED_ORIGINS || 'http://localhost:8080,http://127.0.0.1:8080')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  if (ngrokDomain && !allowedOrigins.includes(`https://${ngrokDomain}`)) {
    allowedOrigins.push(`https://${ngrokDomain}`);
  }

  const defaultPublicUrl = ngrokDomain ? `https://${ngrokDomain}` : 'http://localhost:8080';

  return {
    rootDir: ROOT_DIR,
    port: Number(overrides.port ?? process.env.PORT ?? 8080),
    host: overrides.host || process.env.HOST || '0.0.0.0',
    localHost: (overrides.localHost ?? process.env.LOCAL_HOST ?? '127.0.0.1').trim() || '127.0.0.1',
    publicBaseUrl: (overrides.publicBaseUrl || process.env.PUBLIC_BASE_URL || defaultPublicUrl).replace(/\/+$/, ''),
    ngrokEnabled,
    ngrokDomain,
    ngrokAuthToken,
    dataDir,
    storageDir,
    backupDir,
    webDir,
    maxUploadBytes: Math.max(1, Number(overrides.maxUploadMb ?? process.env.MAX_UPLOAD_MB ?? 100)) * 1024 * 1024,
    jwtAccessSecret: accessSecret,
    jwtRefreshSecret: refreshSecret,
    signedUrlSecret,
    usesEphemeralSecrets: !process.env.JWT_ACCESS_SECRET && !overrides.jwtAccessSecret,
    accessTokenTtlSec: 60 * 60, // 1 hour
    refreshTokenTtlSec: 60 * 60 * 24 * 30, // 30 days
    otpTtlMs: 10 * 60 * 1000, // 10 min
    googleClientId: (overrides.googleClientId ?? process.env.GOOGLE_CLIENT_ID ?? '').trim(),
    googleClientSecret: (overrides.googleClientSecret ?? process.env.GOOGLE_CLIENT_SECRET ?? '').trim(),
    brevoApiKey: (overrides.brevoApiKey ?? process.env.BREVO_API_KEY ?? '').trim(),
    brevoSenderEmail: (overrides.brevoSenderEmail ?? process.env.BREVO_SENDER_EMAIL ?? '').trim(),
    brevoSenderName: (overrides.brevoSenderName ?? process.env.BREVO_SENDER_NAME ?? 'ديجيتال Digital').trim(),
    adminBootstrapPasscode: (overrides.adminBootstrapPasscode ?? process.env.ADMIN_BOOTSTRAP_PASSCODE ?? '').trim(),
    stunUrls: (process.env.STUN_URLS || 'stun:stun.l.google.com:19302').split(',').map((s) => s.trim()).filter(Boolean),
    turnUrls: (process.env.TURN_URLS || '').split(',').map((s) => s.trim()).filter(Boolean),
    turnUsername: (process.env.TURN_USERNAME || '').trim(),
    turnCredential: (process.env.TURN_CREDENTIAL || '').trim(),
    sfuUrl: (process.env.SFU_URL || '').trim(),
    allowedOrigins,
    metaWaApiVersion: process.env.META_WA_API_VERSION || 'v22.0',
    metaWaPhoneNumberId: (process.env.META_WA_PHONE_NUMBER_ID || '').trim(),
    metaWaAccessToken: (process.env.META_WA_ACCESS_TOKEN || '').trim(),
    metaWaWebhookVerifyToken: (process.env.META_WA_WEBHOOK_VERIFY_TOKEN || '').trim(),
  };
}
