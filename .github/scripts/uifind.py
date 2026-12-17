#!/usr/bin/env python3
"""1.11.2: print the tap point of the first node whose resource-id matches <id-regex> or whose text/content-desc
matches <text-regex> (case-insensitive). Usage: uifind.py <ui.xml> <id-regex> <text-regex>. Exit 1 when none."""
import re
import sys

xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
rid = re.compile(sys.argv[2], re.I) if sys.argv[2] else None
rtx = re.compile(sys.argv[3], re.I) if len(sys.argv) > 3 and sys.argv[3] else None
cands = []
for m in re.finditer(r"<node\b[^>]*/?>", xml):
    tag = m.group(0)
    get = lambda k: (re.search(r'\b%s="([^"]*)"' % k, tag) or [None, ""])[1]
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if not b:
        continue
    x1, y1, x2, y2 = (int(g) for g in b.groups())
    if x2 - x1 < 4 or y2 - y1 < 4:
        continue
    pt = ((x1 + x2) // 2, (y1 + y2) // 2)
    if rid and rid.search(get("resource-id")):
        cands.append((0, pt))
    elif rtx and (rtx.search(get("text")) or rtx.search(get("content-desc"))):
        cands.append((1, pt))
if not cands:
    sys.stderr.write("uifind: nothing matches id=%r text=%r\n" % (sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else ""))
    sys.exit(1)
cands.sort(key=lambda c: c[0])
print(*cands[0][1])
