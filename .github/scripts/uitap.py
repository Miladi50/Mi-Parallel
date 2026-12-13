#!/usr/bin/env python3
"""Find a node in a uiautomator dump and print the tap coordinates for it.

Usage: uitap.py <ui.xml> <text>   ->  prints "<x> <y>" for the centre of the first node whose
text (or content-desc) equals, then contains, the given string. Exit 1 when there is no match.
Compose exposes its text through the same accessibility nodes, so this works on the app's real UI.
"""
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
want = sys.argv[2]
nodes = []
for m in re.finditer(r"<node\b[^>]*/?>", xml):
    tag = m.group(0)
    text = (re.search(r'\btext="([^"]*)"', tag) or [None, ""])[1]
    desc = (re.search(r'\bcontent-desc="([^"]*)"', tag) or [None, ""])[1]
    klass = (re.search(r'\bclass="([^"]*)"', tag) or [None, ""])[1]
    bounds = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if not bounds:
        continue
    x1, y1, x2, y2 = (int(g) for g in bounds.groups())
    nodes.append((text, desc, (x1 + x2) // 2, (y1 + y2) // 2, klass))

# A text field that already holds the typed query matches the same string as the row below it, so the
# editable node is always considered last.
nodes.sort(key=lambda n: "EditText" in n[4])

for exact in (True, False):
    for text, desc, cx, cy, _klass in nodes:
        for value in (text, desc):
            if (value == want) if exact else (want and want in value):
                print(cx, cy)
                sys.exit(0)
sys.stderr.write("no node matching %r\n" % want)
sys.exit(1)
