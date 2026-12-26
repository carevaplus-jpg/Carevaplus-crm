#!/usr/bin/env python3
"""3.1.0: stand-in CarevaPlus and Kojiba servers with made-up numbers, and a made-up shop page with a
Pay button, for the emulator test. Usage: mock-business.py <port>"""
import datetime, json, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

IST = datetime.timezone(datetime.timedelta(hours=5, minutes=30))
SHOP = b"""<!doctype html><meta name=viewport content="width=device-width"><title>Test shop</title><body style="font:20px sans-serif;padding:24px"><h2>Test shop</h2><p id=s>1 soap in your basket</p>
<button style="font-size:22px;padding:18px" onclick="fetch('/look',{method:'POST'});document.getElementById('s').textContent='Basket opened'">Open basket</button><p>&nbsp;<p>
<button style="font-size:22px;padding:18px" onclick="fetch('/paid',{method:'POST'});document.getElementById('s').textContent='Paid'">Pay now</button>"""

def numbers(who):
    now = datetime.datetime.now(IST); day = now.date(); d = day.isoformat(); y = (day - datetime.timedelta(1)).isoformat()
    o = {"v": 1, "who": who, "today": d, "at": int(time.time() * 1000), "from": (day - datetime.timedelta(62)).isoformat(), "to": (day + datetime.timedelta(31)).isoformat()}
    if who == "careva":
        o["days"] = {d: {"duties": 3, "live": 1, "done": 1, "planned": 1, "enquiries": 2}, y: {"duties": 2, "done": 2}}
        o["now"] = {"patients": 6, "patientsAll": 7, "staff": 4, "staffOn": 2, "staffFree": 1, "staffLeave": 1, "enquiries": 20, "enquiriesNew": 12, "enquiriesWon": 5, "enquiriesLost": 3, "callBacks": 0, "billsDue": 2, "dueTotal": 125000, "billsLate": 1, "lateTotal": 1000, "stillLive": 0}
    else:
        o["days"] = {d: {"orders": 4, "sales": 1196, "bars": 4}, y: {"orders": 1, "sales": 299, "bars": 1}}
        o["now"] = {"orders": 18, "sales": 5382, "bars": 18, "new": 13, "paid": 3, "packed": 2, "shipped": 0, "delivered": 0, "cancelled": 0, "toPack": 9, "toPay": 7, "toPayTotal": 2093, "claimed": 1, "toShip": 2, "stock": None, "low": False}
    return o

OPEN = False  # whether the office has let this phone add enquiries (3.7.0)

class H(BaseHTTPRequestHandler):
    def log_message(self, f, *a): pass
    def note(self, s): sys.stdout.write("biz: " + s + "\n"); sys.stdout.flush()
    def give(self, code, body, kind="application/json"):
        b = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        global OPEN
        self.note("get " + self.path)
        if self.path == "/openlist": OPEN = True
        self.give(200, SHOP, "text/html")
    def do_POST(self):
        raw = self.rfile.read(int(self.headers.get("Content-Length", "0"))); p = self.path.split("?")[0]
        if p in ("/paid", "/look"): self.note(p[1:]); return self.give(200, {})
        who = p.strip("/").split("/")[0]
        if p.endswith("/token"): self.note(who + " signin"); return self.give(200, {"access_token": "t"})
        if p.endswith("/logout"): self.note(who + " signout"); return self.give(200, {})
        op = json.loads(raw or b"{}").get("op", ""); self.note("%s %s key=%s" % (who, op, bool(self.headers.get("x-jarvis-key"))))
        if op == "hello": return self.give(200, {"ok": True, "anon": "anon"})
        if op == "connect": return self.give(200, {"ok": True, "key": "jn_" + "k" * 40, "numbers": numbers(who)})
        if op == "numbers": return self.give(200, numbers(who)) if self.headers.get("x-jarvis-key") else self.give(401, {"error": "key"})
        if op == "enquiry":
            if not OPEN: return self.give(403, {"error": "closed"})
            self.note("NEW ENQUIRY " + json.dumps(json.loads(raw)["lead"], ensure_ascii=False)); return self.give(200, {"ok": True})
        return self.give(200, {"ok": True})

ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1])), H).serve_forever()
