#!/usr/bin/env python3
"""3.6.0: several stand-in brains behind one address, each with a free limit of its own, for the test of many
jobs at once. They answer after as long as a real one would take, stream their words, send the limit headers
Groq sends, and say 429 when their minute or their day is used up. Nothing here is a real service.
Usage: mock-brains.py <port>.  /spend?model=<part of a name or all>&for=<seconds> uses a brain's limit up;
/calm gives everything back; /seen tells how many were asked at the same moment."""
import json, re, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

LOCK = threading.Lock(); SPENT = {}; SENT = {}; NOW = {"busy": 0, "most": 0, "asked": 0, "refused": 0}
ASKS = {"groq": 10}  # a minute, for each model

def say(*a): print("brains:", *a, flush=True)

def part(i, title, kind="write", needs=(), show=True): return {"id": i, "title": title, "kind": kind, "needs": list(needs), "show": show}

def plan(goal):
    g = goal.lower()
    if "tea shop" in g:
        return {"name": "Tea shop opening", "output": "document", "parts": [
            part(1, "Look up what tea shops charge", "look", show=False), part(2, "Look up the licences needed", "look"),
            part(3, "Write the menu"), part(4, "Work out the starting costs"), part(5, "Plan the opening week"), part(6, "Write the first posts"),
            part(7, "Set the prices", needs=(1, 3)), part(8, "Put the plan in order", needs=(2, 4, 5, 7))]}
    if "phones" in g:
        return {"name": "Three phones compared", "output": "list", "parts": [
            part(1, "Look up the first phone", "look", show=False), part(2, "Look up the second phone", "look", show=False),
            part(3, "Look up the third phone", "look", show=False), part(4, "Compare them and pick one", needs=(1, 2, 3))]}
    if "sports day" in g:
        return {"name": "Sports day", "output": "answer", "parts": [part(1, "List the games"), part(2, "Write the invitation"), part(3, "Fill in the club's app", "screen", (1,)), part(4, "Write the thank-you note", needs=(2,))]}
    return {"name": goal[:30], "output": "answer", "parts": [part(1, "Think it through"), part(2, "Write it out", needs=(1,))]}

def words(title, extra):
    t = title.lower()
    body = {
        "menu": "## Hot\n- Ginger tea\n- Masala tea\n- Filter coffee\n## Snacks\n- Onion vada\n- Butter biscuits",
        "costs": "- Counter and stove: 45,000\n- First month's rent: 12,000\n- Milk, tea and sugar: 9,000\nTogether 66,000 to start.",
        "week": "- Monday: free tasting from 7 to 9\n- Wednesday: bring a friend, second tea free\n- Saturday: snack plate at half price",
        "posts": "- We open on Monday. Come for a ginger tea.\n- \u0BA4\u0BBF\u0B99\u0BCD\u0B95\u0BB3\u0BCD \u0BAE\u0BC1\u0BA4\u0BB2\u0BCD \u0BB5\u0BBE\u0B99\u0BCD\u0B95, \u0B9A\u0BC2\u0B9F\u0BBE\u0BA9 \u0B9F\u0BC0 \u0B95\u0BC1\u0B9F\u0BBF\u0BAF\u0BC1\u0B99\u0BCD\u0B95.",
        "prices": "- Ginger tea: 15\n- Masala tea: 18\n- Filter coffee: 20\nA little under the shops nearby (Stand-in Times).",
        "licences": "- Food registration, renewed each year (Stand-in Gazette)\n- Shop registration with the town",
        "order": "1. Register the shop.\n2. Fit the counter.\n3. Try the menu on friends.\n4. Open on Monday with the tasting.",
        "compare": "- First phone: best battery\n- Second phone: best camera\n- Third phone: lightest\nI'd take the second.",
        "games": "- Sack race\n- Relay\n- Tug of war", "invitation": "Dear parents,\nPlease join us for sports day at ten.", "thank": "Thank you all for coming.",
    }
    out = next((v for k, v in body.items() if k in t), "Here is what came of it: " + title + ".")
    return out + ("\nChanged as you asked: " + extra + "." if extra else "")

SAY = []  # what the stand-in for writing down speech hears next, set by /calls?say=a|b|c

def sort_caller(t):
    t = t.split("The caller said:", 1)[-1].lower(); o = {}
    for w, k, v in (("nurse", "want", "care"), ("nurse", "service", "Home Nursing Care"), ("job", "want", "job"), ("mother", "who", "mother, 72"), ("salem", "place", "Salem"), ("tomorrow", "from", "tomorrow, nights"), ("sample", "name", "Sample Caller")):
        if w in t: o[k] = v
    return o

def answer(req):
    msgs = req.get("messages", []); system = str(msgs[0].get("content", "")); last = str(msgs[-1].get("content", "")); tools = req.get("tools") or []
    if any(t.get("type") == "browser_search" for t in tools): return "Tea 12 to 20 rupees a cup (Stand-in Times). Food registration is renewed each year (Stand-in Gazette).", None, 3.0
    if "You sort what a caller said" in system: return json.dumps(sort_caller(last)), None, 0.6
    if "You plan jobs" in system: return json.dumps(plan(last)), None, 1.6
    if "You change a job" in system: return json.dumps({"redo": [3] if "tea shop" in last else [4], "drop": [], "add": []}), None, 1.4
    if "You check a finished job" in system:
        bad = "NOT done" in last
        return json.dumps({"report": "It's finished, sir. " + ("One part didn't work and is named at the end." if bad else "Every part is in it."), "missing": []}), None, 1.6
    if "one part of a bigger job" in system:
        ask = next((str(m.get("content")) for m in msgs if m.get("role") == "user"), ""); title = ask.split(":", 1)[-1].strip()
        if msgs[-1].get("role") != "tool" and any(t.get("function", {}).get("name") == "web_lookup" for t in tools) and "look" in title.lower():
            return "", ("web_lookup", {"question": title}), 1.2
        extra = re.findall(r"The owner added: (.*)", system)
        return words(title, extra[-1].strip(" .") if extra else ""), None, 6.0
    if '"action"' in system or "operating the owner's Android phone" in system: return json.dumps({"action": "done", "summary": "The club's app is filled in, sir."}), None, 1.0
    return "At your service, sir.", None, 0.5

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def out(self, code, body, kind="application/json", head=()):
        b = body.encode(); self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b)))
        for k, v in head: self.send_header(k, v)
        self.end_headers(); self.wfile.write(b)

    def do_GET(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
        with LOCK:
            if u.path == "/spend": SPENT[q.get("model", "all")] = time.time() + float(q.get("for", "60")); say("spent", q)
            elif u.path == "/calls": SAY[:] = [x for x in q.get("say", "").split("|") if x]; say("callers will say", SAY)
            elif u.path == "/calm": SPENT.clear(); SENT.clear(); NOW.update(busy=NOW["busy"], most=0, asked=0, refused=0); say("calm")
            seen = dict(NOW)
        self.out(200, json.dumps(seen))

    def do_POST(self):
        if self.path.endswith("/audio/transcriptions"):
            b = self.rfile.read(int(self.headers.get("Content-Length", "0"))); at = b.find(b"RIFF"); secs = (len(b) - at) / 32000.0; time.sleep(0.5)
            with LOCK: t = SAY.pop(0) if SAY else ""
            say("wrote down %.1f s of sound (%s): %s" % (secs, "a wav at 16000" if at > 0 and int.from_bytes(b[at + 24:at + 28], "little") == 16000 else "NOT a wav at 16000", t))
            return self.out(200, json.dumps({"text": t, "segments": [{"no_speech_prob": 0.02, "avg_logprob": -0.2, "compression_ratio": 1.1}]}))
        req = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))) or b"{}"); model = str(req.get("model")); t = time.time()
        search = any(x.get("type") == "browser_search" for x in req.get("tools") or [])
        with LOCK:
            sent = SENT.setdefault(model + (" web" if search else ""), []); sent[:] = [x for x in sent if x > t - 60]
            until = max([v for k, v in SPENT.items() if k == "all" or k in model] + [0]); wait = until - t if until > t else (sent[0] + 60 - t if len(sent) >= ASKS["groq"] else 0)
            if wait > 0: NOW["refused"] += 1
            else: sent.append(t); NOW["busy"] += 1; NOW["asked"] += 1; NOW["most"] = max(NOW["most"], NOW["busy"])
            left = max(0, 8000 - 700 * len(sent)); asks = 100 - len(sent)
        head = [("x-ratelimit-limit-tokens", "8000"), ("x-ratelimit-remaining-tokens", str(left)), ("x-ratelimit-reset-tokens", "%.2fs" % ((8000 - left) / 133.0)), ("x-ratelimit-remaining-requests", str(asks)), ("x-ratelimit-reset-requests", "%dm%ds" % (14 * len(sent) // 1, 24))]
        if wait > 0:
            say("429", model, "for %.0f s" % wait)
            return self.out(429, json.dumps({"error": {"message": "Rate limit reached for model `%s`. Please try again in %.1fs." % (model, wait), "type": "tokens", "code": "rate_limit_exceeded"}}), head=head + [("retry-after", str(int(wait) + 1))])
        try:
            text, call, secs = answer(req); say("%s busy=%d %s" % (model, NOW["busy"], (call[0] if call else text[:50].replace("\n", " "))))
            if not req.get("stream"):
                time.sleep(secs); return self.out(200, json.dumps({"choices": [{"index": 0, "message": {"role": "assistant", "content": text}, "finish_reason": "stop"}]}), head=head)
            self.send_response(200); self.send_header("Content-Type", "text/event-stream")
            for k, v in head: self.send_header(k, v)
            self.end_headers()
            def put(delta, end=None): self.wfile.write(("data: " + json.dumps({"choices": [{"index": 0, "delta": delta, "finish_reason": end}]}) + "\n\n").encode()); self.wfile.flush()
            bits = re.findall(r"\S+\s*|\s+", text) or [""]
            if call: time.sleep(secs); put({"tool_calls": [{"index": 0, "id": "c%d" % int(t * 1000), "type": "function", "function": {"name": call[0], "arguments": json.dumps(call[1])}}]})
            else:
                time.sleep(secs * 0.3)
                for b in bits: put({"content": b}); time.sleep(secs * 0.7 / len(bits))
            put({}, "tool_calls" if call else "stop"); self.wfile.write(b"data: [DONE]\n\n"); self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError): say(model, "was hung up on")
        finally:
            with LOCK: NOW["busy"] -= 1

ThreadingHTTPServer.daemon_threads = True
ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1]) if len(sys.argv) > 1 else 8036), H).serve_forever()
