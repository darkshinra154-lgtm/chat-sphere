import crypto from 'node:crypto';
import path from 'node:path';

export function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(String(password), salt, 64).toString('hex');
  return `${salt}:${derived}`;
}

export function verifyPassword(password, storedHash) {
  if (!storedHash || typeof storedHash !== 'string' || !storedHash.includes(':')) return false;
  const [salt, keyHex] = storedHash.split(':');
  if (!salt || !keyHex) return false;
  try {
    const derived = crypto.scryptSync(String(password), salt, 64);
    const keyBuf = Buffer.from(keyHex, 'hex');
    if (derived.length !== keyBuf.length) return false;
    return crypto.timingSafeEqual(derived, keyBuf);
  } catch {
    return false;
  }
}

export function sha256(value) {
  return crypto.createHash('sha256').update(String(value)).digest('hex');
}

export function generateOtp(length = 6) {
  const max = 10 ** length;
  const num = crypto.randomInt(0, max);
  return String(num).padStart(length, '0');
}

export function generateToken(bytes = 32) {
  return crypto.randomBytes(bytes).toString('base64url');
}

function b64urlEncode(input) {
  return Buffer.from(input).toString('base64url');
}

function b64urlDecode(input) {
  return Buffer.from(input, 'base64url').toString('utf8');
}

export function signJwt(payload, secret, ttlSec) {
  const now = Math.floor(Date.now() / 1000);
  const header = { alg: 'HS256', typ: 'JWT' };
  const body = { ...payload, iat: now, exp: now + ttlSec };
  const encodedHeader = b64urlEncode(JSON.stringify(header));
  const encodedBody = b64urlEncode(JSON.stringify(body));
  const signingInput = `${encodedHeader}.${encodedBody}`;
  const sig = crypto.createHmac('sha256', secret).update(signingInput).digest('base64url');
  return `${signingInput}.${sig}`;
}

export function verifyJwt(token, secret) {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const [encodedHeader, encodedBody, sig] = parts;
  const signingInput = `${encodedHeader}.${encodedBody}`;
  const expectedSig = crypto.createHmac('sha256', secret).update(signingInput).digest('base64url');
  try {
    const a = Buffer.from(sig, 'utf8');
    const b = Buffer.from(expectedSig, 'utf8');
    if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;
    const payload = JSON.parse(b64urlDecode(encodedBody));
    const now = Math.floor(Date.now() / 1000);
    if (typeof payload.exp === 'number' && payload.exp <= now) return null;
    return payload;
  } catch {
    return null;
  }
}

export function safeResolveInside(baseDir, candidateRelativePath) {
  const base = path.resolve(baseDir);
  const resolved = path.resolve(base, String(candidateRelativePath || '').replace(/^\/+/, ''));
  if (resolved === base || !resolved.startsWith(base + path.sep)) {
    throw new Error('Path escapes allowed storage boundary');
  }
  return resolved;
}

export function isValidEmail(email) {
  if (typeof email !== 'string') return false;
  const trimmed = email.trim().toLowerCase();
  if (trimmed.length < 5 || trimmed.length > 254) return false;
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmed);
}

export function isValidUsername(username) {
  if (typeof username !== 'string') return false;
  return /^[a-zA-Z0-9._]{3,32}$/.test(username.trim());
}

export function sanitizeString(val, maxLen = 500) {
  if (typeof val !== 'string') return '';
  return val.trim().slice(0, maxLen);
}

export function isSafeHttpUrl(val) {
  if (!val || typeof val !== 'string') return false;
  try {
    const parsed = new URL(val);
    return parsed.protocol === 'https:' || parsed.protocol === 'http:';
  } catch {
    return false;
  }
}

export function sniffMimeType(buffer) {
  if (!Buffer.isBuffer(buffer) || buffer.length < 4) return 'application/octet-stream';
  if (buffer[0] === 0xff && buffer[1] === 0xd8 && buffer[2] === 0xff) return 'image/jpeg';
  if (buffer[0] === 0x89 && buffer[1] === 0x50 && buffer[2] === 0x4e && buffer[3] === 0x47) return 'image/png';
  if (buffer[0] === 0x47 && buffer[1] === 0x49 && buffer[2] === 0x46) return 'image/gif';
  if (buffer.slice(0, 4).toString('ascii') === 'RIFF' && buffer.slice(8, 12).toString('ascii') === 'WEBP') return 'image/webp';
  if (buffer.slice(0, 4).toString('ascii') === '%PDF') return 'application/pdf';
  if (buffer[0] === 0x50 && buffer[1] === 0x4b && (buffer[2] === 0x03 || buffer[2] === 0x05)) return 'application/zip';
  if (buffer.slice(4, 8).toString('ascii') === 'ftyp') return 'video/mp4';
  if (buffer.slice(0, 4).toString('ascii') === 'OggS') return 'audio/ogg';
  if (buffer.slice(0, 3).toString('ascii') === 'ID3' || (buffer[0] === 0xff && (buffer[1] & 0xe0) === 0xe0)) return 'audio/mpeg';
  return 'application/octet-stream';
}

export function createSignedResourceToken(payload, secret, ttlSec = 300) {
  return signJwt({ ...payload, scope: 'media' }, secret, ttlSec);
}

export function verifySignedResourceToken(token, secret) {
  const payload = verifyJwt(token, secret);
  if (!payload || payload.scope !== 'media') return null;
  return payload;
}

export class RateLimiter {
  constructor() {
    this.buckets = new Map();
  }

  check(key, maxRequests = 60, windowMs = 60_000) {
    const now = Date.now();
    let entry = this.buckets.get(key);
    if (!entry || entry.resetAt <= now) {
      entry = { count: 0, resetAt: now + windowMs };
      this.buckets.set(key, entry);
    }
    entry.count += 1;
    const allowed = entry.count <= maxRequests;
    return {
      allowed,
      remaining: Math.max(0, maxRequests - entry.count),
      retryAfterSec: Math.ceil((entry.resetAt - now) / 1000),
    };
  }

  cleanup() {
    const now = Date.now();
    for (const [key, entry] of this.buckets.entries()) {
      if (entry.resetAt <= now) this.buckets.delete(key);
    }
  }
}

export function logAudit(db, { actorUserId = null, action, targetType, targetId = null, metadata = {}, requestId = null }) {
  // Never log message plaintext, OTPs, passwords, or private keys
  const safeMeta = {};
  for (const [k, v] of Object.entries(metadata || {})) {
    if (/password|token|secret|otp|key|plaintext|ciphertext|body|content/i.test(k)) continue;
    safeMeta[k] = typeof v === 'string' ? v.slice(0, 120) : v;
  }
  db.list('audit_events').push({
    id: db.newId('aud'),
    actorUserId,
    action: String(action).slice(0, 80),
    targetType: String(targetType || 'system').slice(0, 40),
    targetId: targetId ? String(targetId).slice(0, 80) : null,
    metadata: safeMeta,
    requestId,
    occurredAt: new Date().toISOString(),
  });
  // Cap audit log size in JSON file
  const events = db.list('audit_events');
  if (events.length > 2000) {
    events.splice(0, events.length - 2000);
  }
  db.markDirty('audit_events');
}
