require("dotenv").config();

const http = require("http");
const startTunnel = require("./tunnel");

const PORT = Number(process.env.PORT || 3000);

const server = http.createServer((req, res) => {
  res.writeHead(200, { "content-type": "text/plain; charset=utf-8" });
  res.end("Hello! Your Node.js project is online.\\n");
});

async function main() {
  server.listen(PORT, "127.0.0.1", async () => {
    console.log(`Local: http://127.0.0.1:${PORT}`);

    try {
      const publicUrl = await startTunnel(PORT);
      console.log(`Public: ${publicUrl}`);
      console.log("Keep this process running. Press Ctrl+C to stop.");

      // Keep Node.js alive while the tunnel is active.
      process.stdin.resume();
    } catch (error) {
      console.error("Tunnel error:", error.message);
      server.close(() => process.exit(1));
    }
  });
}

process.on("SIGINT", async () => {
  console.log("\nStopping...");
  try {
    await require("@ngrok/ngrok").disconnect();
  } catch (_) {}
  server.close(() => process.exit(0));
});

main();
