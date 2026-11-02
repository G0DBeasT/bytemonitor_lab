"""Static server for the ByteMonitor UI preview.

Adds no-store headers so an edit on disk shows up on the next reload instead of
being served from the browser cache (plain `http.server` sends no Cache-Control
at all, which lets the browser reuse a stale copy).
"""
import http.server
import os
import sys

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8000
ROOT = os.path.dirname(os.path.abspath(__file__))
os.chdir(ROOT)

NO_CACHE = (
    ("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0"),
    ("Pragma", "no-cache"),
    ("Expires", "0"),
)


class Handler(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        for key, value in NO_CACHE:
            self.send_header(key, value)
        super().end_headers()

    def log_message(self, fmt, *args):
        sys.stdout.write("%s - [%s] %s\n" % (self.address_string(), self.log_date_time_string(), fmt % args))
        sys.stdout.flush()


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True


if __name__ == "__main__":
    with Server(("0.0.0.0", PORT), Handler) as httpd:
        print(f"ByteMonitor preview on http://0.0.0.0:{PORT} (no-store)", flush=True)
        httpd.serve_forever()
