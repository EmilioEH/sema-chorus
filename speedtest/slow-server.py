"""Serves a 40 MB file slowly, like hotel Wi-Fi. If a file called `broken` exists, it serves a damaged one, fast.

A download that was cut off can carry on where it was, as it can on Hugging Face.
"""
import http.server
import os
import time

SIZE = 40_000_000
CHUNK = 100_000


class Slow(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        broken = os.path.exists("broken")
        asked = self.headers.get("Range", "")
        start = int(asked[6:].split("-")[0]) if asked.startswith("bytes=") else 0
        print(f"asked from byte {start}", flush=True)
        self.send_response(206 if start else 200)
        self.send_header("Content-Length", str(SIZE - start))
        if start:
            self.send_header("Content-Range", f"bytes {start}-{SIZE - 1}/{SIZE}")
        self.send_header("ETag", '"broken"' if broken else '"good"')
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Type", "application/octet-stream")
        self.end_headers()
        left = SIZE - start
        while left:
            n = min(left, CHUNK)
            self.wfile.write((b"B" if broken else b"A") * n)
            left -= n
            time.sleep(0.002 if broken else 0.22)
        print("sent everything", flush=True)


http.server.ThreadingHTTPServer(("0.0.0.0", 8123), Slow).serve_forever()
