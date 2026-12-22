#!/usr/bin/env python3
"""A stand-in Sony TV speaking Simple IP control (TCP, 24-byte messages), for the emulator test."""
import socketserver, sys

state = {"POWR": 1, "VOLU": 20, "AMUT": 0}

class H(socketserver.StreamRequestHandler):
    def handle(self):
        while True:
            line = self.rfile.readline()
            if not line:
                return
            msg = line.decode("ascii", "replace").rstrip("\n")
            print("got", msg, flush=True)
            if len(msg) != 23 or not msg.startswith("*S"):
                continue
            kind, cmd, param = msg[2], msg[3:7], msg[7:23]
            if kind == "E":
                reply = str(state.get(cmd, 0)).zfill(16)
            else:
                if cmd in state:
                    state[cmd] = int(param)
                reply = "0" * 16
            self.wfile.write(("*SA" + cmd + reply + "\n").encode("ascii"))
            self.wfile.flush()

class S(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

S(("0.0.0.0", int(sys.argv[1])), H).serve_forever()
