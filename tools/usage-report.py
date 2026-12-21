#!/usr/bin/env python3
"""Usage report for a Claude Code session (retro 006). Prints AGGREGATE numbers only, never transcript content.

    python3 -I tools/usage-report.py ~/.claude/projects/<project>/<session-id> [--since 2026-11-19T16:00:00+01:00]

Per role and model: API calls, cache-write / cache-read tokens, "$eq" (list API prices as a proxy for limit weight),
max context, images read, cache re-writes after an idle gap of more than 5 minutes (teammate cache TTL), and the
share of cache writes with a 1-hour TTL ("1h %", retro 007 / E10), and summaries ("summ": compact_boundary records,
retro 059). `--since` counts only calls at or after that instant.
"""
import collections
import datetime as dt
import glob
import json
import os
import re
import sys

PRICE = {'opus': (5, 6.25, 0.5, 25), 'sonnet': (3, 3.75, 0.3, 15), 'haiku': (1, 1.25, 0.1, 5)}  # $/M in, cw, cr, out
IDLE = dt.timedelta(minutes=5)


def role_of(path, first):
    m = re.search(r'Act as `([\w-]+)`', first or '')
    if m:
        return m.group(1)
    for r in ('architect', 'backend-lead', 'frontend-lead'):
        if r in path:
            return r
    return None


def main(session, since=None):
    if not os.path.exists(session + '.jsonl'):
        sys.exit(f'no {session}.jsonl: pass ~/.claude/projects/<slug>/<session-id> (the main session id)')
    files = [(session + '.jsonl', 'main')]
    for meta in glob.glob(os.path.join(session, 'subagents', '*.meta.json')):
        files.append((meta.replace('.meta.json', '.jsonl'), json.load(open(meta)).get('agentType', '?')))
    agg = collections.defaultdict(lambda: collections.Counter())
    for path, agent_type in files:
        if not os.path.exists(path):
            continue
        seen, first, last_ts, fam = set(), None, None, None
        role = None
        for line in open(path):
            try:
                o = json.loads(line)
            except ValueError:
                continue
            msg = o.get('message') or {}
            if o.get('subtype') == 'compact_boundary':
                bts = o.get('timestamp')
                if not since or (bts and dt.datetime.fromisoformat(bts.replace('Z', '+00:00')) >= since):
                    agg[(role or role_of(path, first) or agent_type, fam or '?')]['summaries'] += 1
                continue
            if o.get('type') == 'user':
                c = msg.get('content')
                if first is None:
                    first = c if isinstance(c, str) else json.dumps(c)[:3000]
                uts = o.get('timestamp')
                if since and (not uts or dt.datetime.fromisoformat(uts.replace('Z', '+00:00')) < since):
                    c = None
                if isinstance(c, list):
                    for b in c:
                        inner = b.get('content') if b.get('type') == 'tool_result' else [b]
                        if isinstance(inner, list):
                            for x in inner:
                                if isinstance(x, dict) and x.get('type') == 'image':
                                    agg[(role or role_of(path, first) or agent_type, fam or '?')]['images'] += 1
            if o.get('type') != 'assistant' or 'usage' not in msg:
                continue
            key = (msg.get('id'), o.get('requestId'))
            if key in seen:
                continue
            seen.add(key)
            ts = o.get('timestamp')
            t = dt.datetime.fromisoformat(ts.replace('Z', '+00:00')) if ts else None
            if since and (t is None or t < since):
                continue
            role = role or role_of(path, first) or agent_type
            fam = next((f for f in PRICE if f in msg.get('model', '')), 'opus')
            u = msg['usage']
            a = agg[(role, fam)]
            inp, cw, cr, out = (u.get(k) or 0 for k in ('input_tokens', 'cache_creation_input_tokens', 'cache_read_input_tokens', 'output_tokens'))
            p = PRICE[fam]
            a['calls'] += 1
            a['cw'] += cw
            a['cr'] += cr
            a['usd_milli'] += round((inp * p[0] + cw * p[1] + cr * p[2] + out * p[3]) / 1e3)
            a['maxctx'] = max(a['maxctx'], inp + cw + cr)
            a['cw1h'] += (u.get('cache_creation') or {}).get('ephemeral_1h_input_tokens') or 0
            if t:
                if last_ts and t - last_ts > IDLE and cw > 50_000:
                    a['idle_rewrites'] += 1
                    a['idle_rewrite_tokens'] += cw
                last_ts = t
    total = sum(v['usd_milli'] for v in agg.values()) or 1
    print(f"{'role':24} {'model':7} {'calls':>6} {'cacheW M':>9} {'cacheR M':>9} {'$eq':>7} {'share':>6} {'maxctx k':>9} {'imgs':>5} {'idle rw':>8} {'1h %':>5} {'summ':>5}")
    for (role, fam), v in sorted(agg.items(), key=lambda kv: -kv[1]['usd_milli']):
        print(f"{role[:24]:24} {fam:7} {v['calls']:6} {v['cw']/1e6:9.1f} {v['cr']/1e6:9.1f} {v['usd_milli']/1e3:7.0f} "
              f"{v['usd_milli']/total:6.0%} {v['maxctx']/1e3:9.0f} {v['images']:5} {v['idle_rewrites']:8} {v['cw1h'] / (v['cw'] or 1):5.0%} {v['summaries']:5}")
    by_fam = collections.Counter()
    for (_, fam), v in agg.items():
        by_fam[fam] += v['usd_milli']
    print('total $eq', round(total / 1e3), '| by model:', {f: f'{c / total:.0%}' for f, c in by_fam.items()},
          '| idle re-write tokens M:', round(sum(v['idle_rewrite_tokens'] for v in agg.values()) / 1e6, 1))


if __name__ == '__main__':
    args = sys.argv[1:]
    since = None
    if len(args) == 3 and args[1] == '--since':
        since = dt.datetime.fromisoformat(args[2])
        if since.tzinfo is None:
            since = since.astimezone()  # naive = local time (retro 008 crash)
        args = args[:1]
    if len(args) != 1:
        sys.exit(__doc__)
    main(args[0].rstrip('/'), since)
