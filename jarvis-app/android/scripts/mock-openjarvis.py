#!/usr/bin/env python3
"""A stand-in OpenJarvis server for the emulator test: /v1/models, streamed
/v1/chat/completions and /v1/audio/speech (raw 24 kHz PCM), like `jarvis serve`
plus a Kokoro-style voice server. Usage: mock-openjarvis.py <port>"""
import json, math, os, re, struct, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

REPLY = "Good evening, sir. The OpenJarvis brain on your computer is answering, and the voice server is speaking."

FIRST = float(os.environ.get("MOCK_FIRST", "0"))  # how long until a brain's first word
VOICE = float(os.environ.get("MOCK_VOICE", "0"))  # how long until a voice service's first sound
SLOW = float(os.environ.get("MOCK_STREAM", "0"))  # seconds for every 20 letters of a job's plan, as a real brain writes it
THINK = float(os.environ.get("MOCK_THINK", "0"))  # how long a real brain would take for one step

def agent_move(turn, ahead=False):
    """1.0.0: a stand-in for the live agent's brain. Job 'open the Display settings':
    open Settings, tap Display, then done. Any other job just keeps scrolling."""
    if "is it already done" in turn: return {"action": "done", "summary": "It was done already, sir."}
    if "press it by eye" in turn:
        # 3.4.0: a page that is only a picture to the brain: it says where to press, and how the job ends.
        return {"action": "done", "summary": "Pressed it by eye, sir."} if "by eye\" ->" in turn or "by eye ->" in turn else {"action": "tap_at", "x": 500, "y": 400, "what": "that row"}
    if "Screen timeout page" in turn:
        # 3.3.0: a job of several steps; a brain that may plan ahead gives them in one go.
        def item(w): m = re.search(r'\[(\d+)\] [^\n]*"' + w, turn); return int(m.group(1)) if m else None
        end = {"action": "done", "summary": "The screen timeout page is open, sir.", "proof": "30 minutes"}
        if 'tapped "Screen timeout' in turn: return end
        if item("Screen timeout") and "Brightness level" in turn: return {"action": "tap", "id": item("Screen timeout"), **({"then": [end]} if ahead else {})}
        if "App in front: com.android.settings" not in turn: return {"action": "open_app", "app": "Settings"}
        if 'tapped "Display' in turn: i = item("Screen timeout"); return {"action": "tap", "id": i} if i else {"action": "scroll", "direction": "down"}
        i = item("Display"); one = {"action": "tap", "id": i} if i else {"action": "scroll", "direction": "down"}
        return {**one, "then": [{"action": "tap", "target": "Screen timeout"}, end]} if ahead and i else one
    if "Display settings" not in turn and "open Display" not in turn:
        return {"thought": "keep looking", "say": "", "action": "scroll", "direction": "down"}
    if 'tapped "Display' in turn or "Brightness level" in turn:
        return {"action": "done", "summary": "The Display settings are open, sir.", "proof": "Brightness level"}
    if "App in front: com.android.settings" not in turn:
        return {"say": "Opening Settings", "action": "open_app", "app": "Settings"}
    m = re.search(r'\[(\d+)\] [^\n]*"Display', turn)
    if m:
        return {"say": "Here we are", "action": "tap", "id": int(m.group(1))}
    return {"action": "scroll", "direction": "down"}


def mission_move(msgs):
    """3.6.0: a stand-in planner: two parts, the second writes a quotation as a PDF, then the check."""
    system = str(msgs[0].get("content", "")) if msgs else ""
    last = str(msgs[-1].get("content", "")) if msgs else ""
    if "You plan jobs" in system: return json.dumps({"name": "Quotation", "output": "answer", "parts": [{"id": 1, "title": "Work out the prices", "kind": "write", "needs": [], "show": True}, {"id": 2, "title": "Write the quotation as a PDF", "kind": "phone", "needs": [1], "show": False}]}), None
    if "You check a finished job" in system: return '{"report": "The quotation is ready, sir. It comes to 37,760 rupees and it is in your Downloads.", "missing": []}', None
    if "one part of a bigger job" not in system: return None
    if msgs[-1].get("role") == "tool": return "The quotation is saved: " + last[:120], None
    if "Part 1:" in last: return "The website is 2,999 and two apps are 15,000.50 each.", None
    return "", ("make_pdf", {"title": "Quotation for website and apps", "kind": "quotation", "to": "Test Customer", "from": "Test Studio", "text": "Dear customer,\nThank you for asking. Here is what we discussed.", "items": "Website | 1 | 2999\nPhone app with offline mode and two languages | 2 | 15000.50", "tax_percent": "18", "discount": "1000", "closing": "Valid for 15 days."})


def core_move(msgs, tools):
    """3.0.0: a brain that first makes an excuse, then does it when JARVIS insists; and one that wants to delete."""
    names = [t.get("function", {}).get("name", "") for t in tools or []]
    asks = [str(m.get("content", "")) for m in msgs if m.get("role") == "user" and "Note from the phone" not in str(m.get("content", ""))]
    ask = asks[-1] if asks else ""
    # 3.4.0: one press on the page that's open, as the chat's brain asks for it.
    if "Press Connected devices" in ask:
        return ("Done, sir.", None) if msgs[-1].get("role") == "tool" else ("", ("screen_action", {"action": "tap", "text": "Connected devices"}))
    if "Stickies" not in ask: return None
    sys.stdout.write("mock: core tools=%s\n" % ",".join(names)); sys.stdout.flush()
    if msgs[-1].get("role") == "tool": return "Done: " + str(msgs[-1].get("content", ""))[:120], None
    if "delete" in ask.lower(): return "", ("stickies__delete_note", {"title": "milk"})
    if not any("nothing has been done yet" in str(m.get("content", "")) for m in msgs): return "I'm afraid I can't do that, sir.", None
    return "", ("stickies__add_note", {"text": "buy milk"})


class H(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stdout.write("mock: " + (fmt % args) + "\n"); sys.stdout.flush()

    def do_HEAD(self): self.send_response(200); self.send_header("Content-Length", "0"); self.end_headers()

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
            msgs = req.get("messages", [])
            if msgs and "operating the owner's Android phone" in str(msgs[0].get("content", "")):
                last = msgs[-1].get("content", "")
                if isinstance(last, list): last = " ".join(p.get("text", "") for p in last if isinstance(p, dict))
                reply = "Well, let me see." if "the brain talks nonsense" in last else json.dumps(agent_move(last, '"then"' in str(msgs[0].get("content", "")))); time.sleep(THINK)
                front = re.search(r"App in front: [^\n]*", last)
                sys.stdout.write("mock: agent [%s] -> %s\n" % (front.group(0) if front else "?", reply)); sys.stdout.flush()
                self.send_response(200); self.send_header("Content-Type", "text/event-stream"); self.end_headers()
                for i in range(0, len(reply), 20 if SLOW else 100000):
                    chunk = {"choices": [{"index": 0, "delta": {"content": reply[i:i + (20 if SLOW else 100000)]}, "finish_reason": None}]}
                    self.wfile.write(("data: " + json.dumps(chunk) + "\n\n").encode()); self.wfile.flush(); time.sleep(SLOW)
                self.wfile.write(("data: " + json.dumps({"choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}]}) + "\n\ndata: [DONE]\n\n").encode()); self.wfile.flush()
                return
            two = mission_move(msgs) or core_move(msgs, req.get("tools"))
            if two is not None:
                text, call = two
                delta = {"content": text}
                if call: delta["tool_calls"] = [{"index": 0, "id": "c1", "type": "function", "function": {"name": call[0], "arguments": json.dumps(call[1])}}]
                sys.stdout.write("mock: mission -> %s %s\n" % (text[:60], call[0] if call else "")); sys.stdout.flush(); time.sleep(4)
                self.send_response(200); self.send_header("Content-Type", "text/event-stream"); self.end_headers()
                self.wfile.write(("data: " + json.dumps({"choices": [{"index": 0, "delta": delta, "finish_reason": None}]}) + "\n\ndata: [DONE]\n\n").encode()); self.wfile.flush()
                return
            self.send_response(200); self.send_header("Content-Type", "text/event-stream"); self.end_headers()
            time.sleep(FIRST)
            for w in REPLY.split(" "):
                chunk = {"choices": [{"index": 0, "delta": {"content": w + " "}, "finish_reason": None}]}
                self.wfile.write(("data: " + json.dumps(chunk) + "\n\n").encode()); self.wfile.flush(); time.sleep(0.03)
            done = {"choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}]}
            self.wfile.write(("data: " + json.dumps(done) + "\n\ndata: [DONE]\n\n").encode()); self.wfile.flush()
        elif self.path == "/v1/responses":
            req = json.loads(raw or b"{}")
            content = req["input"][0]["content"]
            turn = " ".join(c.get("text", "") for c in content if c.get("type") == "input_text")
            has_image = any(c.get("type") == "input_image" for c in content)
            reply = json.dumps(agent_move(turn))
            sys.stdout.write("mock: astra model=%s image=%s -> %s\n" % (req.get("model"), has_image, reply)); sys.stdout.flush()
            body = json.dumps({"output": [{"type": "message", "content": [{"type": "output_text", "text": reply}]}], "usage": {"input_tokens": 3000, "output_tokens": 200}}).encode()
            self.send_response(200); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
        elif self.path == "/v1/audio/speech":
            req = json.loads(raw or b"{}")
            sys.stdout.write("mock: speech voice=%s format=%s text=%r\n" % (req.get("voice"), req.get("response_format"), req.get("input", "")[:40])); sys.stdout.flush()
            rate = 24000; secs = min(2.5, 0.06 * len(req.get("input", "")) + 0.3)
            pcm = b"".join(struct.pack("<h", int(6000 * math.sin(2 * math.pi * 220 * i / rate) * (0.5 + 0.5 * math.sin(2 * math.pi * 3 * i / rate)))) for i in range(int(rate * secs)))
            time.sleep(VOICE)
            self.send_response(200); self.send_header("Content-Type", "audio/pcm"); self.end_headers()
            for i in range(0, len(pcm), 4800):
                self.wfile.write(pcm[i:i + 4800]); self.wfile.flush()
        else:
            self.send_response(404); self.end_headers()

ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1]) if len(sys.argv) > 1 else 8000), H).serve_forever()
