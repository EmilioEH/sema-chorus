"""Serves a 40 MB file slowly, like hotel Wi-Fi. If a file called `broken` exists, it serves a damaged one, fast."""
import http.server
import os
import time

SIZE = 40_000_000


class Slow(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        broken = os.path.exists("broken")
        chunk = (b"B" if broken else b"A") * 100_000
        self.send_response(200)
        self.send_header("Content-Length", str(SIZE))
        self.send_header("Content-Type", "application/octet-stream")
        self.end_headers()
        for _ in range(SIZE // len(chunk)):
            self.wfile.write(chunk)
            time.sleep(0.002 if broken else 0.22)
        print("sent everything", flush=True)


http.server.ThreadingHTTPServer(("0.0.0.0", 8123), Slow).serve_forever()
