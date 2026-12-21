#!/usr/bin/env python3
"""A stand-in OpenJarvis server for the emulator test: /v1/models, streamed
/v1/chat/completions and /v1/audio/speech (raw 24 kHz PCM), like `jarvis serve`
plus a Kokoro-style voice server. Usage: mock-openjarvis.py <port>"""
import json, math, struct, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

REPLY = "Good evening, sir. The OpenJarvis brain on your computer is answering, and the voice server is speaking."

class H(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stdout.write("mock: " + (fmt % args) + "\n"); sys.stdout.flush()

    def do_GET(self):
        if self.path.rstrip("/") == "/v1/models":
            body = json.dumps({"object": "list", "data": [{"id": "qwen3:8b", "owned_by": "ollama"}, {"id": "llama3.2", "owned_by": "ollama"}]}).encode()
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()

    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0")); raw = self.rfile.read(n)
        if self.path == "/v1/chat/completions":
            req = json.loads(raw or b"{}")
            sys.stdout.write("mock: chat model=%s stream=%s\n" % (req.get("model"), req.get("stream"))); sys.stdout.flush()
            self.send_response(200); self.send_header("Content-Type", "text/event-stream"); self.end_headers()
            for w in REPLY.split(" "):
                chunk = {"choices": [{"index": 0, "delta": {"content": w + " "}, "finish_reason": None}]}
                self.wfile.write(("data: " + json.dumps(chunk) + "\n\n").encode()); self.wfile.flush(); time.sleep(0.03)
            done = {"choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}]}
            self.wfile.write(("data: " + json.dumps(done) + "\n\ndata: [DONE]\n\n").encode()); self.wfile.flush()
        elif self.path == "/v1/audio/speech":
            req = json.loads(raw or b"{}")
            sys.stdout.write("mock: speech voice=%s format=%s text=%r\n" % (req.get("voice"), req.get("response_format"), req.get("input", "")[:40])); sys.stdout.flush()
            rate = 24000; secs = min(2.5, 0.06 * len(req.get("input", "")) + 0.3)
            pcm = b"".join(struct.pack("<h", int(6000 * math.sin(2 * math.pi * 220 * i / rate) * (0.5 + 0.5 * math.sin(2 * math.pi * 3 * i / rate)))) for i in range(int(rate * secs)))
            self.send_response(200); self.send_header("Content-Type", "audio/pcm"); self.end_headers()
            for i in range(0, len(pcm), 4800):
                self.wfile.write(pcm[i:i + 4800]); self.wfile.flush()
        else:
            self.send_response(404); self.end_headers()

ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1]) if len(sys.argv) > 1 else 8000), H).serve_forever()
