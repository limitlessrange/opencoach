#!/usr/bin/env python3
"""The package cycles of dev.opencoach.core, read from the imports in its sources (BL-216, ADR 0045 §6).

    python3 -I tools/core-cycles.py [Type=package ...]

Prints the packages and dependencies in the cycle as CoreArchitectureTest counts them. Type=package simulates moving that
type (simple name) into that package; SHOW=1 lists per dependency the types that make it. Without moves the result must
equal core-package-cycles.txt and each difference is printed: this reads imports, the test reads classes and decides.
Known on 2026-12-18, the counts still equal: `fitness -> call` only here (a `const` the compiler inlines) and
`onboarding -> planner` only in the test (a type used without an import).
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, '..', 'backend', 'core', 'src', 'main', 'kotlin', 'dev', 'opencoach', 'core')
LIST = os.path.join(HERE, '..', 'backend', 'core', 'src', 'test', 'resources', 'architecture', 'core-package-cycles.txt')

moves = dict(a.split('=', 1) for a in sys.argv[1:])
edges, uses = {}, {}
for d, _, files in os.walk(SRC):
    for f in files:
        if not f.endswith('.kt'):
            continue
        text = open(os.path.join(d, f)).read()
        frm = re.search(r'^package dev\.opencoach\.core\.?(\S*)', text, re.M).group(1).split('.')[0]
        if not frm:
            continue
        edges.setdefault(frm, set())
        for m in re.finditer(r'^import dev\.opencoach\.core\.(\S+)', text, re.M):
            parts = m.group(1).split('.')
            to = moves.get(parts[-1], parts[0])
            if to != frm:
                edges[frm].add(to)
                uses.setdefault((frm, to), set()).add(parts[-1])


def reach(start):
    seen, todo = set(), list(edges.get(start, ()))
    while todo:
        n = todo.pop()
        if n not in seen:
            seen.add(n)
            todo += edges.get(n, ())
    return seen


r = {k: reach(k) for k in edges}
cycle = sorted(f'{a} -> {b}' for a, ts in edges.items() for b in ts if a in r.get(b, ()))
packages = sorted({p for c in cycle for p in c.split(' -> ')})
print(len(packages), 'packages,', len(cycle), 'dependencies:', ' '.join(packages))
if os.environ.get('SHOW'):
    for c in cycle:
        print(' ', c, sorted(uses[tuple(c.split(' -> '))]))
if not moves:
    known = {line.split('#')[0].strip() for line in open(LIST)} - {''}
    for c in sorted(known ^ set(cycle)):
        print('differs from core-package-cycles.txt:', c)
