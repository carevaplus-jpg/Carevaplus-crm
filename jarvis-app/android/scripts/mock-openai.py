#!/usr/bin/env python3
"""A stand-in for OpenAI's sign-in and plan use, and for ElevenLabs' MCP server, for the emulator test.
Built from the companies' published pages. Usage: mock-openai.py <port> <host the phone sees>"""
import base64, json, re, subprocess, sys, tempfile, time, os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, urlencode

PORT = int(sys.argv[1]); ROOT = f"http://{sys.argv[2]}:{PORT}"
D = tempfile.mkdtemp(); KEY = os.path.join(D, "k.pem")
subprocess.run(["openssl", "genrsa", "-out", KEY, "2048"], check=True, capture_output=True)
MOD = bytes.fromhex(subprocess.run(["openssl", "rsa", "-in", KEY, "-noout", "-modulus"], check=True, capture_output=True, text=True).stdout.strip().split("=")[1])
b64 = lambda b: base64.urlsafe_b64encode(b).rstrip(b"=").decode()
codes = {}; full = {"on": False}

def say(*a): print("mock:", *a, flush=True)
def jwt(claims):
    body = b64(json.dumps({"alg": "RS256", "kid": "k1"}).encode()) + "." + b64(json.dumps(claims).encode())
    return body + "." + b64(subprocess.run(["openssl", "dgst", "-sha256", "-sign", KEY], input=body.encode(), check=True, capture_output=True).stdout)

def move(turn):
    """The live agent's brain for the jobs in the test."""
    job = re.search(r"Job: ([^\n]*)", turn).group(1).lower(); did = turn.split("Done so far:")[1].split("Current screen:")[0]; screen = turn.split("Current screen:")[1]
    def item(w): m = re.search(r"\[(\d+)\] [^\n]*\"" + w, screen); return int(m.group(1)) if m else None
    if "running late" in job:
        # 3.3.0: writing and sending in one thought, on the little chat page below.
        if "held back" in did: return {"action": "done", "summary": "I held it back, sir. Nothing was sent."}
        if 'tapped "Send' in did: return {"action": "done", "summary": "I told Ravi, sir."}
        i = item("Message"); return {"action": "type", "id": i, "text": "I'm running late, start without me", "then": [{"action": "tap", "target": "Send"}, {"action": "done", "summary": "I told Ravi, sir."}]} if i else {"action": "wait", "seconds": 2}
    if "com.android.settings" not in screen and "open Settings" not in did: return {"say": "Opening Settings", "action": "open_app", "app": "Settings"}
    if "name" in job and "asked the owner" not in did: return {"action": "ask", "question": "What should I look for?"}
    if "display" in job:
        if 'tapped "Display' in did or "Brightness level" in screen: return {"action": "done", "summary": "The Display settings are open, sir."}
        i = item("Display"); return {"say": "Here we are", "action": "tap", "id": i} if i else {"action": "scroll", "direction": "down"}
    m = re.search(r"they said: ([^\n]*)", did)
    if m or "battery" in job:
        if 'tapped "Battery' in did: return {"action": "done", "summary": "Battery is open, sir."}
        i = item("Battery"); return {"action": "tap", "id": i} if i else {"action": "scroll", "direction": "down"}
    # Down and up by turns, so the page keeps changing for as long as it's left to it.
    return {"action": "scroll", "direction": "up" if did.count("scroll down") > did.count("scroll up") else "down"}

def answer(req):
    ins = req.get("instructions", ""); texts = [p.get("text", "") for i in req["input"] if i.get("type") == "message" and i.get("role") == "user" for p in i["content"] if p.get("type") == "input_text"]; last = texts[-1] if texts else ""
    if "operating the owner's Android phone" in ins: return json.dumps(move(last))
    if "You check another assistant's work" in ins: return '{"done": true, "why": ""}'
    if "live interpreter" in ins:
        if "natural, polite, everyday spoken Tamil" in ins: return "காலையில் 2 மாத்திரை சாப்பிடுங்கள்." if "2" in last else "எங்கே வலிக்கிறது?"
        return "It hurts here, since 3 days." if "3" in last else "Thank you very much."
    return "Good evening, sir. This answer came through your ChatGPT plan."

CHAT = """<!doctype html><meta name=viewport content="width=device-width"><title>Ravi</title><style>body{margin:0;font:17px sans-serif;background:#f3efe9;height:100vh;display:flex;flex-direction:column}
header{background:#fff;padding:16px;font-weight:600}#t{flex:1;padding:14px}#t div{max-width:75%;padding:10px 14px;margin:8px 0;border-radius:16px;background:#fff}#t .me{margin-left:auto;background:#d9f7c4}footer{display:flex;padding:10px 10px 46vh;gap:8px}input{flex:1;font:inherit;padding:13px 16px;border:0;border-radius:24px}button{font:inherit;border:0;border-radius:24px;padding:0 20px;background:#128c5a;color:#fff}</style>
<header>Ravi</header><div id=t><div>Are you coming? We start at six.</div></div><footer><input id=m aria-label=Message placeholder=Message><button onclick="var d=document.createElement('div');d.className='me';d.textContent=m.value;t.append(d);m.value=''">Send</button></footer>"""

class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def out(self, code, body, kind="application/json", extra=()):
        b = body if isinstance(body, bytes) else (body if isinstance(body, str) else json.dumps(body)).encode()
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b)))
        for k, v in extra: self.send_header(k, v)
        self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        if u.path == "/.well-known/openid-configuration": return self.out(200, {"issuer": ROOT, "jwks_uri": ROOT + "/jwks", "revocation_endpoint": ROOT + "/revoke"})
        if u.path == "/jwks": return self.out(200, {"keys": [{"kid": "k1", "kty": "RSA", "n": b64(MOD), "e": "AQAB"}]})
        if u.path == "/api/accounts/authorize":
            say("authorize client=%s name=%s scope=%s redirect=%s" % (q.get("client_id"), q.get("agent_name_hint"), q.get("scope"), q.get("redirect_uri")))
            ok = q.get("code_challenge_method") == "S256" and q.get("resource") == "https://api.openai.com/v1" and q.get("nonce") and q.get("ext_agent_host_id"); cid = "app_test1" if q.get("client_id") == "dynamic_agent_client" else q.get("client_id")
            if not ok: return self.out(400, "missing parts", "text/plain")
            codes["c1"] = (q["nonce"], cid)
            return self.out(302, b"", "text/plain", [("Location", q["redirect_uri"] + "?" + urlencode({"code": "c1", "state": q["state"], "client_id": cid}))])
        if u.path == "/v1/models": return self.out(200, {"models": [{"slug": "gpt-test-luna", "display_name": "GPT Test Luna", "visibility": "list"}, {"slug": "gpt-test-sol", "display_name": "GPT Test Sol", "visibility": "list"}]}) if self.headers.get("Authorization", "").startswith("Bearer plan-") else self.out(401, {})
        if u.path == "/chat": return self.out(200, CHAT, "text/html; charset=utf-8")
        if u.path == "/full": full["on"] = True; return self.out(200, "ok", "text/plain")
        # ElevenLabs: signs in apps by their public page about themselves.
        if u.path.startswith("/.well-known/oauth-protected-resource"): return self.out(200, {"resource": ROOT + "/v1/mcp", "authorization_servers": [ROOT], "scopes_supported": ["creative"]})
        if u.path.startswith("/.well-known/oauth-authorization-server"): return self.out(200, {"authorization_endpoint": ROOT + "/allow", "token_endpoint": ROOT + "/token", "client_id_metadata_document_supported": True})
        if u.path == "/allow":
            say("eleven allow client=%s" % q.get("client_id")); return self.out(302, b"", "text/plain", [("Location", q["redirect_uri"] + "?" + urlencode({"code": "e1", "state": q["state"]}))])
        if u.path == "/clip.mp3": return self.out(200, b"ID3" + b"\0" * 2000, "audio/mpeg")
        self.out(404, {})
    def do_POST(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        if self.path == "/api/accounts/oauth/token":
            f = {k: v[0] for k, v in parse_qs(raw.decode()).items()}; say("token", f.get("grant_type"), f.get("client_id"))
            nonce, cid = codes.get("c1", ("", ""))
            r = {"access_token": "plan-1", "refresh_token": "r1", "expires_in": 3600, "scope": "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"}
            if f.get("grant_type") == "authorization_code": r["id_token"] = jwt({"iss": ROOT, "aud": cid, "sub": "user-test", "name": "Test Owner", "email": "owner@example.com", "nonce": nonce, "exp": int(time.time()) + 3600})
            return self.out(200, r)
        if self.path == "/revoke": say("revoked"); return self.out(200, {})
        if self.path == "/token": say("eleven token"); return self.out(200, {"access_token": "el-1", "refresh_token": "el-r", "expires_in": 3600})
        if self.path == "/v1/responses":
            req = json.loads(raw); bad = [k for k in ("temperature", "max_output_tokens", "user", "metadata", "top_p") if k in req]
            if bad or req.get("store") is not False or not req.get("stream"): say("REFUSED", bad); return self.out(400, {"error": {"code": "subscription_sharing_unsupported_capability", "param": (bad or ["store"])[0]}})
            if full["on"]: say("full"); return self.out(429, {"error": {"code": "subscription_sharing_usage_limit_exceeded", "message": "limit"}})
            text = answer(req); say("plan model=%s -> %s" % (req.get("model"), text[:90]))
            self.send_response(200); self.send_header("Content-Type", "text/event-stream"); self.send_header("Connection", "close"); self.end_headers(); self.close_connection = True
            for w in re.findall(r"\S+\s*", text): self.wfile.write(("data: " + json.dumps({"type": "response.output_text.delta", "delta": w}) + "\n\n").encode()); self.wfile.flush()
            self.wfile.write(("data: " + json.dumps({"type": "response.completed", "response": {"usage": {"total_tokens": 900}}}) + "\n\n").encode()); self.wfile.flush(); return
        if self.path == "/v1/mcp":
            if self.headers.get("Authorization") != "Bearer el-1": return self.out(401, {}, extra=[("WWW-Authenticate", "Bearer")])
            q = json.loads(raw); m = q.get("method")
            if "id" not in q: return self.out(202, b"")
            if m == "initialize": r = {"protocolVersion": "2025-06-18", "capabilities": {"tools": {}}, "serverInfo": {"name": "ElevenLabs", "version": "1"}}
            elif m == "tools/list": r = {"tools": [{"name": n, "description": n, "inputSchema": {"type": "object"}} for n in ("creative_generate_speech", "creative_list_voices", "creative_get_flow_run_status", "account_get_usage", "agents_outbound_call")]}
            else:
                n = q["params"]["name"]; say("eleven", n, json.dumps(q["params"].get("arguments", {}))[:160])
                o = {"creative_generate_speech": {"flow_id": "f1", "session_ids": ["s1"], "poll_after_seconds": 1}, "creative_get_flow_run_status": {"all_completed": True, "generation_links": [ROOT + "/clip.mp3"]}, "creative_list_voices": {"voices": [{"voice_id": "v1", "name": "Test voice"}]}}.get(n, {"character_count": 2500, "character_limit": 10000})
                r = {"content": [{"type": "text", "text": json.dumps(o)}]}
            return self.out(200, {"jsonrpc": "2.0", "id": q["id"], "result": r}, extra=[("Mcp-Session-Id", "s1")])
        self.out(404, {})

ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
