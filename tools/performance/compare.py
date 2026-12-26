#!/usr/bin/env python3
"""The verdict of tools/performance-check.sh: the median of each page, old release against new version.

    python3 -I tools/performance/compare.py <the times PagesSimulation wrote> <pages> <rounds>

Red (exit 3): a page that is SLOWER_MS and SLOWER_SHARE slower than in the old release, or one that takes more than LIMIT_MS.
Set on 2026-12-23: 0.1.0 against itself differed 1 ms at most, and its slowest page took 44 ms.
"""
import statistics
import sys

SLOWER_MS = 5
SLOWER_SHARE = 0.25
LIMIT_MS = 150

times = {}
for line in open(sys.argv[1]):
    server, page, ms = line.rstrip('\n').split('\t')
    times.setdefault(page, {}).setdefault(server, []).append(int(ms))
pages, rounds = int(sys.argv[2]), int(sys.argv[3])
if len(times) != pages or any(len(of.get(server, [])) != rounds for of in times.values() for server in ('old', 'new')):
    sys.exit(f'not every page was measured: {pages} pages, {rounds} times on both servers')

red = 0
print(f"      {'median in ms':<32}{'old':>8}{'new':>8}")
for page, of in times.items():
    old, new = statistics.median(of['old']), statistics.median(of['new'])
    why = []
    if new - old >= SLOWER_MS and new - old >= SLOWER_SHARE * old:
        why.append('slower than the old release')
    if new > LIMIT_MS:
        why.append(f'more than {LIMIT_MS} ms')
    red += bool(why)
    print(f"{'WRONG' if why else 'ok   '} {page:<32}{old:>8g}{new:>8g}  {', '.join(why)}".rstrip())
sys.exit(3 if red else 0)
