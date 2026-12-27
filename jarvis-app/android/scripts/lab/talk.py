"""Reads the log of the talk test: tap to listening, last word to first sound, and where the time went."""
import re, sys, statistics as st
name, path = sys.argv[1], sys.argv[2]; turns = open(path).read().split("== "); tap, first, end = [], [], []
prev = turns[0]
for t in turns[1:]:
    said, _, rest = t.partition("\n")
    def at(p):
        m = re.search(r"^\s*(\d+\.\d+).*" + p, prev, re.M); return float(m.group(1)) if m else None
    d, s, l, r, v = at("LabTap *: down"), at("Ear *: start"), at("Ear *: last word"), at("Ear *: results"), at("first sound in")
    if d and s: tap.append((s - d) * 1000)
    if l and v: first.append((v - l) * 1000)
    if l and r: end.append((r - l) * 1000)
    print(f"{name} said '{said}': tap to listening {int((s-d)*1000) if d and s else '?'} ms, end heard after {int((r-l)*1000) if l and r else '?'}, first sound after {int((v-l)*1000) if l and v else '?'}")
    prev = rest
for k, x in (("tap_to_listening_ms", tap), ("end_heard_ms", end), ("first_sound_ms", first)):
    print(f"{name} {k} {int(st.median(x)) if x else '?'}")
