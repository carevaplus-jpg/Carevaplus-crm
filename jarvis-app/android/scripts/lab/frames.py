"""One line from dumpsys gfxinfo: pictures drawn, how many came late, and the work the app itself does for each (not the test phone's slow graphics)."""
import re, sys, statistics as st
name, what, path = sys.argv[1:4]; t = open(path).read()
def g(p): m = re.search(p, t); return m.group(1) if m else "?"
ui, whole, head = [], [], None
for line in t.splitlines():
    if line.startswith("Flags,"): head = line.strip(",").split(","); continue
    c = line.strip(",").split(",")
    if head and len(c) == len(head) and c[0] in ("0", "1"):
        r = dict(zip(head, map(int, c)))
        if r["SyncQueued"] > r["HandleInputStart"] > 0: ui.append((r["SyncQueued"] - r["HandleInputStart"]) / 1e6)
        if r["FrameCompleted"] > r["IntendedVsync"] > 0: whole.append((r["FrameCompleted"] - r["IntendedVsync"]) / 1e6)
q = lambda x, p: f"{sorted(x)[min(len(x) - 1, int(len(x) * p))]:.1f}" if x else "?"
print(f"{name} {what}: {g(r'Total frames rendered: (\d+)')} pictures, late {g(r'Janky frames: \d+ \(([\d.]+%)\)')}, whole {g(r'50th percentile: (\d+)')}/{g(r'90th percentile: (\d+)')}/{g(r'99th percentile: (\d+)')} ms, own work {q(ui, .5)}/{q(ui, .9)}/{q(ui, .99)} ms of {len(ui)}")
