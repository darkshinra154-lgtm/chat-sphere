import crypto from 'node:crypto';
import { verifyJwt } from './security.mjs';

export function sendJson(res, status, data, requestId = null) {
  const payload = requestId && status >= 400 ? { ...data, requestId } : data;
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(body),
    'x-content-type-options': 'nosniff',
    'cache-control': 'no-store',
    ...(requestId ? { 'x-request-id': requestId } : {}),
  });
  res.end(body);
}

export function sendError(res, status, code, message, requestId = null, details = undefined) {
  sendJson(res, status, {
    error: {
      code,
      message,
      ...(details !== undefined ? { details } : {}),
    },
  }, requestId);
}

export async function readBody(req, maxBytes = 10 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(Object.assign(new Error('Payload too large'), { status: 413, code: 'PAYLOAD_TOO_LARGE' }));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

export async function readJsonBody(req, maxBytes = 2 * 1024 * 1024) {
  const buf = await readBody(req, maxBytes);
  if (buf.length === 0) return {};
  try {
    const parsed = JSON.parse(buf.toString('utf8'));
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw Object.assign(new Error('JSON object required'), { status: 400, code: 'INVALID_JSON' });
    }
    return parsed;
  } catch (err) {
    if (err.status) throw err;
    throw Object.assign(new Error('Malformed JSON body'), { status: 400, code: 'INVALID_JSON' });
  }
}

export function requireAuth(req, db, config) {
  const header = req.headers.authorization || '';
  if (!header.startsWith('Bearer ')) return null;
  const token = header.slice(7).trim();
  const claims = verifyJwt(token, config.jwtAccessSecret);
  if (!claims || claims.type !== 'access') return null;

  const session = db.list('sessions').find((s) => s.id === claims.sid && !s.revokedAt && new Date(s.expiresAt).getTime() > Date.now());
  if (!session) return null;

  const user = db.list('users').find((u) => u.id === claims.sub && u.accountState !== 'deleted');
  if (!user) return null;

  return { user, session, deviceId: claims.did || session.deviceId || null, claims };
}

export function requireAdmin(req, db, config) {
  const auth = requireAuth(req, db, config);
  if (auth && auth.user.platformRole === 'admin') {
    return { mode: 'user_admin', user: auth.user };
  }
  const header = req.headers.authorization || '';
  if (header.startsWith('Bearer ')) {
    const claims = verifyJwt(header.slice(7).trim(), config.jwtAccessSecret);
    if (claims && claims.type === 'admin_session') {
      return { mode: 'admin_console', user: { id: 'admin_console', displayName: 'مدير المنصة', platformRole: 'admin' } };
    }
  }
  return null;
}

export function publicUser(user) {
  return {
    id: user.id,
    displayName: user.displayName,
    username: user.username || null,
    bio: user.bio || '',
    avatarMediaId: user.avatarMediaId || null,
    accountState: user.accountState,
    platformRole: user.platformRole || 'user',
    isBusiness: Boolean(user.isBusiness),
    emailVerified: Boolean(user.emailVerified),
    createdAt: user.createdAt,
  };
}

export function selfUser(user, db) {
  const identities = db.list('user_identities').filter((i) => i.userId === user.id).map((i) => ({ provider: i.provider, verifiedAt: i.verifiedAt }));
  const privacy = db.list('privacy_settings').find((p) => p.userId === user.id) || {};
  return {
    ...publicUser(user),
    email: user.email || null,
    usernameKeyEnabled: Boolean(user.usernameKeyEnabled),
    twoStepEnabled: Boolean(user.twoStepEnabled),
    identities,
    privacy,
  };
}

export function matchRoute(pattern, pathname) {
  const pParts = pattern.split('/').filter(Boolean);
  const aParts = pathname.split('/').filter(Boolean);
  if (pParts.length !== aParts.length) return null;
  const params = {};
  for (let i = 0; i < pParts.length; i++) {
    if (pParts[i].startsWith(':')) {
      params[pParts[i].slice(1)] = decodeURIComponent(aParts[i]);
    } else if (pParts[i] !== aParts[i]) {
      return null;
    }
  }
  return params;
}

export function newRequestId() {
  return crypto.randomUUID().slice(0, 12);
}
