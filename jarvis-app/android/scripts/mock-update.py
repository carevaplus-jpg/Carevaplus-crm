"""Serves an APK at a steady, phone-like speed. /app.apk works; /drop.apk hangs up part of the way.
Usage: mock-update.py <port> <apk> <bytes per second>"""
import http.server, os, sys, time

port, apk, rate = int(sys.argv[1]), sys.argv[2], int(sys.argv[3])


class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        size = os.path.getsize(apk)
        self.send_response(200)
        self.send_header("Content-Length", str(size))
        self.end_headers()
        stop = size * 45 // 100 if self.path.startswith("/drop") else size
        sent, t0 = 0, time.time()
        with open(apk, "rb") as f:
            while sent < stop:
                b = f.read(min(128 * 1024, stop - sent))
                self.wfile.write(b)
                sent += len(b)
                time.sleep(max(0, sent / rate - (time.time() - t0)))
        print("mock: sent", sent, "of", size, self.path, flush=True)


http.server.ThreadingHTTPServer(("", port), H).serve_forever()
