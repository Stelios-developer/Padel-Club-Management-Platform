const http = require("node:http"),
  fs = require("node:fs"),
  path = require("node:path");
const root = path.join(__dirname, "src");
// Keep the preview boundary identical to the assets copied into the web image.
const publicAssets = new Set([
  "index.html",
  "assets/padel-court-blue.webp",
  "shell/styles.css",
  "shell/responsive.css",
  "shell/clean.css",
  "assistant/assistant.css",
  "app.js",
  "server-access/api.js",
  "session/auth.js",
  "demo/demo.js",
  "demo/demo-play.js",
  "demo/demo-reception.js",
  "shared/utils.js",
  "server-access/idempotency.js",
  "server-access/messages.js",
  "server-access/resources.js",
  "games/play.js",
  "reception/reception.js",
  "app-config.json",
  "shell/application.js",
  "assistant/assistant.js",
  "shared/components.js",
  "shell/dialogs.js",
  "profile/dialog.js",
  "bookings/dialog.js",
  "memberships/dialog.js",
  "games/dialog.js",
  "reception/dialog.js",
  "settings/settings.js",
  "shell/events.js",
  "shell/events/actions.js",
  "shell/events/fields.js",
  "shell/events/forms.js",
  "shell/pages.js",
  "notifications/notifications.js",
  "shell/state.js",
  "shell/view.js",
]);
const mime = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".webp": "image/webp",
};
function createPreviewServer() {
  return http.createServer((req, res) => {
    if (!["GET", "HEAD"].includes(req.method)) {
      res.writeHead(405, { Allow: "GET, HEAD" });
      return res.end();
    }
    let requested;
    try {
      requested = decodeURIComponent(
        new URL(req.url, "http://localhost").pathname,
      );
    } catch {
      res.writeHead(400);
      return res.end();
    }
    if (requested.startsWith("/api/")) {
      res.writeHead(503, { "Content-Type": "application/problem+json" });
      return res.end(
        JSON.stringify({
          detail:
            "Το backend δεν έχει ξεκινήσει. Χρησιμοποίησε τη λειτουργία επίδειξης ή ξεκίνησε το Docker Compose.",
        }),
      );
    }
    const asset = requested === "/" ? "index.html" : requested.slice(1);
    if (!publicAssets.has(asset)) {
      res.writeHead(404);
      return res.end();
    }
    const file = path.join(root, asset);
    fs.readFile(file, (error, data) => {
      if (error) {
        res.writeHead(404);
        return res.end();
      }
      res.writeHead(200, {
        "Content-Type": mime[path.extname(file)] || "application/octet-stream",
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
      });
      res.end(data);
    });
  });
}

module.exports = { createPreviewServer, publicAssets };

if (require.main === module)
  createPreviewServer().listen(process.env.PORT || 3000, "127.0.0.1", () =>
    console.log(
      "Padel Club web: http://localhost:" + (process.env.PORT || 3000),
    ),
  );
