import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { createConfig } from './config.mjs';
import { JsonDatabase } from './db.mjs';
import { newRequestId, sendError, sendJson } from './httpUtils.mjs';
import { handleMediaRoutes, registerMediaDirs } from './media.mjs';
import { handleAuthAndUserRoutes } from './routes/authAndUsers.mjs';
import { handleExtensionRoutes } from './routes/extensions.mjs';
import { handleMessagingRoutes } from './routes/messaging.mjs';
import { handleSocialRoutes } from './routes/social.mjs';
import { RateLimiter, safeResolveInside } from './security.mjs';
import { startTunnel, stopTunnel } from './tunnel.mjs';
import { WebSocketHub } from './ws.mjs';

const STATIC_MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.ico': 'image/x-icon',
};

export function createDigitalServer(overrides = {}) {
  const config = createConfig(overrides);
  const db = new JsonDatabase(config.dataDir, config.backupDir);
  db.init();
  registerMediaDirs(config);

  const wsHub = new WebSocketHub({ db, config });
  const rateLimiter = new RateLimiter();

  // Periodic background TTL cleanup (statuses, expired OTPs, disappearing messages, invites)
  const cleanupTimer = setInterval(() => {
    try {
      db.runTtlCleanup();
      rateLimiter.cleanup();
    } catch (err) {
      console.error('[cleanup]', err.message);
    }
  }, 60_000);
  if (cleanupTimer.unref) cleanupTimer.unref();

  const server = http.createServer(async (req, res) => {
    const requestId = newRequestId();
    const origin = req.headers.origin;
    if (origin && (config.allowedOrigins.includes(origin) || origin.startsWith('http://localhost:') || origin.startsWith('http://127.0.0.1:'))) {
      res.setHeader('access-control-allow-origin', origin);
      res.setHeader('vary', 'Origin');
      res.setHeader('access-control-allow-methods', 'GET, POST, PUT, PATCH, DELETE, OPTIONS');
      res.setHeader('access-control-allow-headers', 'Content-Type, Authorization, X-Requested-With, ngrok-skip-browser-warning');
    }
    res.setHeader('x-content-type-options', 'nosniff');
    res.setHeader('referrer-policy', 'strict-origin-when-cross-origin');

    if (req.method === 'OPTIONS') {
      res.writeHead(204);
      res.end();
      return;
    }

    const url = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
    const pathname = url.pathname;
    const method = req.method || 'GET';

    // Health check & readiness
    if (method === 'GET' && pathname === '/health') {
      sendJson(res, 200, {
        status: 'ok',
        service: 'digital-platform-server',
        uptimeSec: Math.floor(process.uptime()),
        stats: db.getStats(),
      });
      return;
    }

    try {
      if (pathname.startsWith('/v1/')) {
        const handled =
          (await handleMediaRoutes({ req, res, pathname, url, method, db, config, requestId })) ||
          (await handleAuthAndUserRoutes({ req, res, pathname, url, method, db, config, wsHub, rateLimiter, requestId })) ||
          (await handleMessagingRoutes({ req, res, pathname, url, method, db, config, wsHub, requestId })) ||
          (await handleSocialRoutes({ req, res, pathname, url, method, db, config, wsHub, requestId })) ||
          (await handleExtensionRoutes({ req, res, pathname, url, method, db, config, wsHub, requestId }));

        if (!handled) {
          sendError(res, 404, 'ROUTE_NOT_FOUND', 'المسار غير موجود.', requestId);
        }
        return;
      }

      // Serve web portal & protected admin dashboard
      if (method === 'GET') {
        let targetRel = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
        if (targetRel === 'admin' || targetRel === 'admin/') targetRel = 'admin.html';
        if (targetRel === 'download' || targetRel === 'download/') targetRel = 'download.html';

        let filePath;
        try {
          filePath = safeResolveInside(config.webDir, targetRel);
        } catch {
          sendError(res, 403, 'FORBIDDEN', 'مسار غير مسموح.', requestId);
          return;
        }
        if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
          filePath = path.join(config.webDir, 'index.html');
        }
        if (fs.existsSync(filePath)) {
          const ext = path.extname(filePath).toLowerCase();
          res.writeHead(200, {
            'content-type': STATIC_MIME[ext] || 'application/octet-stream',
            'x-content-type-options': 'nosniff',
          });
          fs.createReadStream(filePath).pipe(res);
          return;
        }
      }

      sendError(res, 404, 'NOT_FOUND', 'الصفحة غير موجودة.', requestId);
    } catch (err) {
      const status = err.status || 500;
      const code = err.code || 'INTERNAL_ERROR';
      if (status >= 500) {
        console.error(`[${requestId}]`, method, pathname, err.message);
      }
      sendError(res, status, code, status >= 500 ? 'حدث خطأ داخلي في الخادم.' : err.message, requestId);
    }
  });

  server.on('upgrade', (req, socket, head) => {
    wsHub.handleUpgrade(req, socket, head);
  });

  return {
    server,
    db,
    config,
    wsHub,
    async start() {
      return new Promise((resolve) => {
        server.listen(config.port, config.host, () => {
          const addr = server.address();
          resolve({ port: addr.port, host: config.host });
        });
      });
    },
    async stop() {
      clearInterval(cleanupTimer);
      wsHub.close();
      db.flushSync();
      return new Promise((resolve) => server.close(resolve));
    },
  };
}

// Start directly when executed as main module
const isMain = process.argv[1] && path.resolve(process.argv[1]) === path.resolve(new URL(import.meta.url).pathname);
if (isMain) {
  const app = createDigitalServer();
  app.start().then(async ({ port, host }) => {
    console.log(`Digital Platform Server listening on http://${host}:${port}`);
    if (app.config.ngrokEnabled) {
      try {
        const publicUrl = await startTunnel(port, {
          authtoken: app.config.ngrokAuthToken,
          domain: app.config.ngrokDomain,
          localHost: app.config.localHost,
        });
        app.config.publicBaseUrl = publicUrl.replace(/\/+$/, '');
        console.log(`Public (ngrok): ${app.config.publicBaseUrl}`);
        console.log('Keep this process running. Press Ctrl+C to stop.');
      } catch (err) {
        console.error('Tunnel error:', err.message);
      }
    }
    if (app.config.usesEphemeralSecrets) {
      console.warn('Warning: Using ephemeral JWT secrets. Set JWT_ACCESS_SECRET / JWT_REFRESH_SECRET in .env for production.');
    }
    if (!app.config.brevoApiKey) {
      console.warn('Info: BREVO_API_KEY is not set. Email OTP delivery will report BREVO_NOT_CONFIGURED.');
    }
    if (!app.config.googleClientId) {
      console.warn('Info: GOOGLE_CLIENT_ID is not set. Google OAuth sign-in will report GOOGLE_OAUTH_NOT_CONFIGURED.');
    }
  });

  const shutdown = async () => {
    console.log('\nStopping...');
    await stopTunnel();
    await app.stop();
    process.exit(0);
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}
