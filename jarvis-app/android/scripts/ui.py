"""Finds a screen element in a uiautomator dump by text or description and prints its centre."""
import re, sys, xml.etree.ElementTree as ET

def main(dump, wanted):
    root = ET.parse(dump).getroot()
    best = None
    # While a page is still being drawn, a button can be reported as filling the whole screen; its middle is somewhere else altogether.
    whole = next((n.get("bounds") for n in root.iter("node")), None)
    for n in root.iter("node"):
        text = n.get("text", ""); desc = n.get("content-desc", "")
        if wanted.startswith("content-desc:"):
            if desc != wanted[13:]:
                continue
            text = desc = wanted
        elif wanted.startswith("class:"):
            text = n.get("class", ""); wanted_cls = wanted[6:]
            if text != wanted_cls:
                continue
            text = wanted
        if wanted in (text, desc) or (best is None and (wanted in text or wanted in desc)):
            if n.get("bounds") == whole:
                continue
            m = re.findall(r"\d+", n.get("bounds", ""))
            if len(m) == 4:
                x1, y1, x2, y2 = map(int, m)
                best = ((x1 + x2) // 2, (y1 + y2) // 2)
                if wanted in (text, desc):
                    break
    if best is None:
        sys.exit(1)
    print(best[0], best[1])

main(sys.argv[1], sys.argv[2])
