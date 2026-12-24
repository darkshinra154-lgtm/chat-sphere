/**
 * Expose an already-running local HTTP server through ngrok using @ngrok/ngrok.
 * Reads NGROK_AUTHTOKEN, optional NGROK_DOMAIN, and optional LOCAL_HOST from environment.
 * Dynamic import ensures local server and unit tests still run cleanly before `npm install`.
 */
let activeListener = null;

export async function startTunnel(port, options = {}) {
  const token = (options.authtoken ?? process.env.NGROK_AUTHTOKEN ?? '').trim();
  if (!token) {
    throw new Error('NGROK_AUTHTOKEN is missing. Add it to server/.env before starting the tunnel.');
  }

  let ngrokModule;
  try {
    ngrokModule = await import('@ngrok/ngrok');
  } catch {
    throw new Error('Package @ngrok/ngrok is not installed. Run `cd server && npm install` first.');
  }
  const ngrok = ngrokModule.default || ngrokModule;

  const localHost = (options.localHost ?? process.env.LOCAL_HOST ?? '127.0.0.1').trim() || '127.0.0.1';
  const domain = (options.domain ?? process.env.NGROK_DOMAIN ?? '').trim();

  const forwardOptions = {
    addr: `http://${localHost}:${port}`,
    authtoken: token,
  };
  if (domain) {
    forwardOptions.domain = domain.replace(/^https?:\/\//i, '').replace(/\/+$/, '');
  }

  activeListener = await ngrok.forward(forwardOptions);
  return activeListener.url();
}

export async function stopTunnel() {
  try {
    if (activeListener && typeof activeListener.close === 'function') {
      await activeListener.close();
    }
    const ngrokModule = await import('@ngrok/ngrok').catch(() => null);
    const ngrok = ngrokModule?.default || ngrokModule;
    if (ngrok && typeof ngrok.disconnect === 'function') {
      await ngrok.disconnect();
    }
  } catch {
    // Ignore shutdown errors
  } finally {
    activeListener = null;
  }
}
