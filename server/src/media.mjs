import fs from 'node:fs';
import path from 'node:path';
import { createSignedResourceToken, safeResolveInside, sha256, sniffMimeType, verifySignedResourceToken } from './security.mjs';
import { readBody, requireAuth, sendError, sendJson } from './httpUtils.mjs';

export function registerMediaDirs(config) {
  fs.mkdirSync(path.join(config.storageDir, 'media'), { recursive: true });
  fs.mkdirSync(path.join(config.storageDir, 'releases'), { recursive: true });
}

export async function handleMediaRoutes({ req, res, pathname, url, method, db, config, requestId }) {
  // Upload binary content using signed upload token
  if (method === 'PUT' && pathname.startsWith('/v1/media/upload/')) {
    const token = url.searchParams.get('token') || '';
    const claims = verifySignedResourceToken(token, config.signedUrlSecret);
    if (!claims || claims.action !== 'upload') {
      sendError(res, 401, 'INVALID_UPLOAD_TOKEN', 'رابط الرفع غير صالح أو منتهي الصلاحية.', requestId);
      return true;
    }
    const media = db.list('media_objects').find((m) => m.id === claims.mediaId);
    if (!media) {
      sendError(res, 404, 'MEDIA_NOT_FOUND', 'سجل الملف غير موجود.', requestId);
      return true;
    }
    const buf = await readBody(req, config.maxUploadBytes);
    const verifiedMime = media.encrypted ? 'application/octet-stream' : sniffMimeType(buf);
    const destPath = safeResolveInside(config.storageDir, media.storageKey);
    fs.mkdirSync(path.dirname(destPath), { recursive: true });
    fs.writeFileSync(destPath, buf);

    media.byteSize = buf.length;
    media.checksum = sha256(buf);
    media.contentTypeVerified = verifiedMime;
    media.scanStatus = 'stored';
    media.uploadedAt = new Date().toISOString();
    db.markDirty('media_objects');
    await db.commit();

    sendJson(res, 200, { mediaId: media.id, byteSize: media.byteSize, checksum: media.checksum, contentTypeVerified: verifiedMime });
    return true;
  }

  // Download binary content using signed download token (supports HTTP Range)
  if (method === 'GET' && pathname.startsWith('/v1/media/download/')) {
    const token = url.searchParams.get('token') || '';
    const claims = verifySignedResourceToken(token, config.signedUrlSecret);
    if (!claims || claims.action !== 'download') {
      sendError(res, 401, 'INVALID_DOWNLOAD_TOKEN', 'رابط التنزيل غير صالح أو منتهي الصلاحية.', requestId);
      return true;
    }
    const media = db.list('media_objects').find((m) => m.id === claims.mediaId && !m.deletedAt);
    if (!media) {
      sendError(res, 404, 'MEDIA_NOT_FOUND', 'الملف غير موجود أو تم حذفه.', requestId);
      return true;
    }
    const filePath = safeResolveInside(config.storageDir, media.storageKey);
    if (!fs.existsSync(filePath)) {
      sendError(res, 404, 'FILE_MISSING', 'الملف غير متوفر على التخزين.', requestId);
      return true;
    }

    const stat = fs.statSync(filePath);
    const range = req.headers.range;
    const contentType = media.contentTypeVerified || 'application/octet-stream';
    if (range) {
      const match = /bytes=(\d*)-(\d*)/.exec(range);
      const start = match && match[1] ? Number(match[1]) : 0;
      const end = match && match[2] ? Math.min(Number(match[2]), stat.size - 1) : stat.size - 1;
      if (start >= stat.size || start > end) {
        res.writeHead(416, { 'content-range': `bytes */${stat.size}` });
        res.end();
        return true;
      }
      res.writeHead(206, {
        'content-type': contentType,
        'content-range': `bytes ${start}-${end}/${stat.size}`,
        'accept-ranges': 'bytes',
        'content-length': end - start + 1,
        'x-content-type-options': 'nosniff',
      });
      fs.createReadStream(filePath, { start, end }).pipe(res);
      return true;
    }

    res.writeHead(200, {
      'content-type': contentType,
      'content-length': stat.size,
      'accept-ranges': 'bytes',
      'x-content-type-options': 'nosniff',
      'cache-control': 'private, max-age=300',
    });
    fs.createReadStream(filePath).pipe(res);
    return true;
  }

  // Create upload intent
  if (method === 'POST' && pathname === '/v1/media/upload-intent') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = JSON.parse((await readBody(req, 64 * 1024)).toString('utf8') || '{}');
    const maxMb = db.getFlags().media_max_mb?.config?.maxMb || 100;
    const declaredSize = Number(body.byteSize || 0);
    if (declaredSize > maxMb * 1024 * 1024) {
      sendError(res, 413, 'FILE_TOO_LARGE', `الحجم يتجاوز الحد المسموح (${maxMb} ميجابايت).`, requestId);
      return true;
    }

    const mediaId = db.newId('med');
    const storageKey = `media/${auth.user.id}/${mediaId}.bin`;
    const media = {
      id: mediaId,
      ownerUserId: auth.user.id,
      storageKey,
      originalName: String(body.fileName || 'file.bin').replace(/[^a-zA-Z0-9._\u0600-\u06FF -]/g, '').slice(0, 120),
      contentTypeDeclared: String(body.contentType || 'application/octet-stream').slice(0, 80),
      contentTypeVerified: null,
      byteSize: 0,
      checksum: null,
      encrypted: Boolean(body.encrypted),
      encryptionMetadata: body.encryptionMetadata || null,
      viewOnce: Boolean(body.viewOnce),
      openedBy: [],
      conversationId: body.conversationId || null,
      createdAt: new Date().toISOString(),
      deletedAt: null,
      scanStatus: 'pending',
    };
    db.list('media_objects').push(media);
    db.markDirty('media_objects');
    await db.commit();

    const uploadToken = createSignedResourceToken({ mediaId, action: 'upload', uid: auth.user.id }, config.signedUrlSecret, 900);
    sendJson(res, 201, {
      mediaId,
      uploadUrl: `${config.publicBaseUrl}/v1/media/upload/${mediaId}?token=${encodeURIComponent(uploadToken)}`,
      expiresInSec: 900,
    });
    return true;
  }

  // Signed download URL for authorized viewer
  const dlMatch = /^\/v1\/media\/([^/]+)\/download-url$/.exec(pathname);
  if (method === 'GET' && dlMatch) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const mediaId = dlMatch[1];
    const media = db.list('media_objects').find((m) => m.id === mediaId && !m.deletedAt);
    if (!media) { sendError(res, 404, 'MEDIA_NOT_FOUND', 'الملف غير موجود.', requestId); return true; }

    const isOwner = media.ownerUserId === auth.user.id;
    const isConvMember = media.conversationId && db.list('conversation_members').some((m) => m.conversationId === media.conversationId && m.userId === auth.user.id && !m.leftAt);
    if (!isOwner && !isConvMember) {
      sendError(res, 403, 'FORBIDDEN', 'ليست لديك صلاحية الوصول لهذا الملف.', requestId);
      return true;
    }

    if (media.viewOnce && !isOwner && media.openedBy.includes(auth.user.id)) {
      sendError(res, 410, 'VIEW_ONCE_CONSUMED', 'تم فتح هذا المحتوى لمرة واحدة بالفعل وانتهت صلاحيته.', requestId);
      return true;
    }
    if (media.viewOnce && !isOwner) {
      media.openedBy.push(auth.user.id);
      db.markDirty('media_objects');
      await db.commit();
    }

    const token = createSignedResourceToken({ mediaId, action: 'download', uid: auth.user.id }, config.signedUrlSecret, 300);
    sendJson(res, 200, {
      mediaId,
      downloadUrl: `${config.publicBaseUrl}/v1/media/download/${mediaId}?token=${encodeURIComponent(token)}`,
      contentType: media.contentTypeVerified,
      byteSize: media.byteSize,
      encrypted: media.encrypted,
      encryptionMetadata: media.encryptionMetadata,
      expiresInSec: 300,
    });
    return true;
  }

  return false;
}
