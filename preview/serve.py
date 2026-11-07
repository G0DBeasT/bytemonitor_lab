#!/usr/bin/env python3
"""Serve the design preview without reusing stale HTML, CSS or JavaScript.

Run from the repository root: python3 preview/serve.py
The standard-library server alone does not set Cache-Control. Versioned asset
URLs cannot help if a browser keeps serving an old index.html without asking
the server for it. Always return the current document and development assets;
fingerprinted URLs also isolate releases in proxies and older browser caches.
"""
from argparse import ArgumentParser
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

PREVIEW_ROOT = Path(__file__).resolve().parent
PREVIEW_BUILD = "20261106-21"


class PreviewHandler(SimpleHTTPRequestHandler):
    @staticmethod
    def is_live_asset(path):
        return urlsplit(path).path.endswith(("/", ".html", ".css", ".js"))

    @staticmethod
    def is_document(path):
        return urlsplit(path).path.endswith(("/", ".html"))

    def send_head(self):
        # Browsers can retain Last-Modified validators from the old plain
        # http.server. Ignore those validators for live preview assets so even
        # a conditional request receives the full current response, not a 304.
        if self.is_live_asset(self.path):
            del self.headers["If-Modified-Since"]
            del self.headers["If-None-Match"]
        return super().send_head()

    def end_headers(self):
        if self.is_live_asset(self.path):
            self.send_header("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate, proxy-revalidate")
            self.send_header("Pragma", "no-cache")
            self.send_header("Expires", "0")
            self.send_header("Surrogate-Control", "no-store")
            self.send_header("CDN-Cache-Control", "no-store")
            self.send_header("Vary", "*")
        if self.is_document(self.path):
            # Ask the browser to drop any cached copies for this preview origin
            # when it navigates to the current document. Storage is not cleared.
            self.send_header("Clear-Site-Data", '"cache"')
        self.send_header("X-Preview-Build", PREVIEW_BUILD)
        self.send_header("X-Content-Type-Options", "nosniff")
        super().end_headers()


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8000)
    parser.add_argument("--bind", default="0.0.0.0")
    args = parser.parse_args()
    handler = partial(PreviewHandler, directory=str(PREVIEW_ROOT))
    with ThreadingHTTPServer((args.bind, args.port), handler) as server:
        print(f"ByteMonitor preview: http://{args.bind}:{args.port}", flush=True)
        print(f"Build {PREVIEW_BUILD}; HTML/CSS/JS: no-store", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
