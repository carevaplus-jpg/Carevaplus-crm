#!/usr/bin/env python3
"""A stand-in service that speaks MCP (Streamable HTTP) and wants a key, for the emulator test."""
import json, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TEXT = lambda n, d: {"type": "object", "properties": {n: {"type": "string", "description": d}}, "required": [n]}
TOOLS = [{"name": "add_note", "description": "Add a sticky note", "inputSchema": TEXT("text", "What it says"), "annotations": {"readOnlyHint": False}},
         {"name": "delete_note", "description": "Delete a sticky note for good", "inputSchema": TEXT("title", "Which one"), "annotations": {"destructiveHint": True}}]

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def out(self, code, body=None, extra=()):
        b = json.dumps(body).encode() if body is not None else b""
        self.send_response(code); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers(); self.wfile.write(b)
    def do_POST(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        if self.headers.get("Authorization") != "Bearer test-key-3":
            print("refused", flush=True); return self.out(401, {}, [("WWW-Authenticate", "Bearer")])
        q = json.loads(raw); m = q.get("method"); print(m, json.dumps(q.get("params", {})), flush=True)
        if "id" not in q: return self.out(202)
        if m == "initialize": r = {"protocolVersion": "2025-06-18", "capabilities": {"tools": {}}, "serverInfo": {"name": "Stickies", "version": "1"}}
        elif m == "tools/list": r = {"tools": TOOLS}
        elif m == "tools/call": r = {"content": [{"type": "text", "text": "Note saved." if q["params"]["name"] == "add_note" else "Note deleted."}]}
        else: return self.out(200, {"jsonrpc": "2.0", "id": q["id"], "error": {"code": -32601, "message": "no such thing"}})
        self.out(200, {"jsonrpc": "2.0", "id": q["id"], "result": r}, [("Mcp-Session-Id", "s1")])

ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1])), H).serve_forever()
