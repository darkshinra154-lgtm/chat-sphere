const ngrok = require("@ngrok/ngrok");

/**
 * Expose an already-running local HTTP server through ngrok.
 * @param {number|string} port Local server port.
 * @returns {Promise<string>} Public ngrok URL.
 */
async function startTunnel(port) {
  const token = process.env.NGROK_AUTHTOKEN;

  if (!token) {
    throw new Error("NGROK_AUTHTOKEN is missing. Add it to your .env file.");
  }

  const options = {
    addr: `http://127.0.0.1:${port}`,
    authtoken: token
  };

  if (process.env.NGROK_DOMAIN) {
    options.domain = process.env.NGROK_DOMAIN.trim();
  }

  const listener = await ngrok.forward(options);
  return listener.url();
}

module.exports = startTunnel;
