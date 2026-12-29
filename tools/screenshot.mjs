#!/usr/bin/env node
// Layout check + screenshots for agents (no dependencies; Node >= 22 for the built-in WebSocket).
//
//   node tools/screenshot.mjs <url> [--widths 360,1440,3440] [--schemes light,dark] [--out <dir>] [--wait-for <css>] [--name <base>]
//
// Starts its OWN headless Chrome (temporary profile, free port) and stops it afterwards. Uses DevTools device
// emulation because headless Chrome's --window-size cannot go below 500 px. For every width x scheme it writes
// <out>/<name|path+query slug>-<width>-<scheme>.png and prints one JSON line {url,width,scheme,viewport,scrollWidth,overflowing,png}.
// Optional: --eval <js> (runs after hydration, awaitPromise; result in the line as "eval"), --expect <css> (must match at the shot, else exit 1), --measure <css> (per match
// {selector,left,right,top,width} in "measure"), --now <ISO> (the page clock starts there; pair it with fixture-server's /__set?now=).
// --text <percent>: the browser's own text size, as a person sets it (200 = a default of 32 px), so `rem` counts in media queries too;
// `documentElement.style.fontSize` in --eval leaves those at 16 px and shows faults nobody meets, and hides others (#318).
// D6 line (always): per width x scheme `D6 <route> <width> <scheme> primary=<n>` after the JSON line, n = visible ink Primary buttons
// (D71: .ui-btn, .wk-primary, .v3-btn, .bm-primary); the JSON line also has d6Primary and d6Buttons. > 1 prints OVER; --strict-d6 makes it exit 1.
// OVERLAP line (only with a finding): per width x scheme `OVERLAP <route> <width> <scheme> n=<pairs>`, text boxes from different text nodes that
// overlap by >= 4 px both ways (fixed/sticky bars left out; with a modal dialog open only the dialog's text, #158); the JSON line has "overlaps". --strict-overlap makes n > 0 exit 1.
// PICTURES line (always, last): how many pictures were made and the names of those with a finding.
// Exit code 1 if any page has horizontal overflow (scrollWidth > viewport width) or shows Next's error boundary, so it doubles as a check.
// Chrome: $CHROME_PATH, else the default macOS / Linux locations.
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createServer } from 'node:net';

const args = process.argv.slice(2);
const url = args.find((a) => !a.startsWith('--') && !args[args.indexOf(a) - 1]?.startsWith('--'));
const opt = (name, def) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : def; };
if (!url) { console.error('usage: node tools/screenshot.mjs <url> [--widths 360,1440,3440] [--schemes light,dark] [--out dir] [--wait-for css]'); process.exit(2); }
const widths = opt('widths', '360,1440,3440').split(',').map(Number);
const schemes = opt('schemes', 'light,dark').split(',');
const outDir = opt('out', join(tmpdir(), 'gc-screens'));
const waitFor = opt('wait-for', null);
const name = opt('name', null); // file base name; default: path + query slug, so /?date=X and / don't overwrite
const evalJs = opt('eval', null); // JS run in the page after hydration (readyState complete + --wait-for); result goes into the JSON line as "eval"
const expectCss = opt('expect', null); // CSS that must match when the picture is taken: after --eval and the resize to the full page (retro 068)
const measure = opt('measure', null); // CSS selector; per match {selector,left,right,top,width} goes into the JSON line as "measure"
const nowOpt = opt('now', null); // ISO instant: the page's Date starts there (and keeps ticking), so "today" matches a pinned fixture server
const textPercent = Number(opt('text', '100')); // the browser's default text size in percent
if (!(textPercent >= 50 && textPercent <= 500)) { console.error(`--text: a percentage from 50 to 500, not ${opt('text', '')}`); process.exit(2); }
const strictD6 = args.includes('--strict-d6'); // exit 1 when a view shows more than one Primary button (the D6 line is always printed)
// D71 Primary role selectors (the Primary fill, V5-3 §2.5). Keep in sync with docs/design/v4/decisions.md D71.
const PRIMARY_SELECTORS = '.ui-btn, .wk-primary, .v3-btn, .bm-primary, .en-primary';
mkdirSync(outDir, { recursive: true });

const chromePath = [process.env.CHROME_PATH, '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  '/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'].find((p) => p && existsSync(p));
if (!chromePath) { console.error('Chrome not found; set CHROME_PATH'); process.exit(2); }

const port = await new Promise((resolve) => { const s = createServer(); s.listen(0, () => { const p = s.address().port; s.close(() => resolve(p)); }); });
const profile = mkdtempSync(join(tmpdir(), 'gc-chrome-'));
const chrome = spawn(chromePath, ['--headless=new', `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`,
  '--no-first-run', '--no-default-browser-check', '--hide-scrollbars', 'about:blank'], { stdio: 'ignore' });
const cleanup = () => { try { chrome.kill(); } catch {} ; try { rmSync(profile, { recursive: true, force: true }); } catch {} };
process.on('exit', cleanup);

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let version;
for (let i = 0; i < 50 && !version; i++) { try { version = await (await fetch(`http://127.0.0.1:${port}/json/version`)).json(); } catch { await sleep(200); } }
if (!version) { console.error('Chrome did not start'); process.exit(2); }

async function shoot(width, scheme) {
  const target = await (await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, { method: 'PUT' })).json();
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((r) => ws.addEventListener('open', r, { once: true }));
  let id = 0; const pending = new Map();
  ws.addEventListener('message', (e) => { const m = JSON.parse(e.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); } });
  const send = (method, params = {}) => new Promise((r) => { const i = ++id; pending.set(i, r); ws.send(JSON.stringify({ id: i, method, params })); });
  const evaluate = async (expression) => (await send('Runtime.evaluate', { expression, returnByValue: true })).result?.result?.value;
  // --eval: awaitPromise, so the snippet may be async; a thrown error comes back as {error}
  const evaluateUser = async (expression) => {
    const r = (await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })).result;
    return r?.exceptionDetails ? { error: r.exceptionDetails.exception?.description ?? r.exceptionDetails.text } : r?.result?.value;
  };
  const metrics = (height) => send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: width < 600 });

  await metrics(900);
  await send('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: scheme }] });
  await send('Page.enable');
  if (textPercent !== 100) {
    const set = await send('Page.setFontSizes', { fontSizes: { standard: Math.round(textPercent * 0.16), fixed: Math.round(textPercent * 0.13) } });
    if (set.error) { console.error(`--text: this Chrome cannot set the text size: ${set.error.message}`); process.exit(2); }
  }
  if (nowOpt) {
    const t = Date.parse(nowOpt);
    if (Number.isNaN(t)) { console.error(`--now: not an ISO date: ${nowOpt}`); process.exit(2); }
    await send('Page.addScriptToEvaluateOnNewDocument', { source: `(() => { const D = Date, off = ${t} - D.now();
      class F extends D { constructor(...a) { a.length ? super(...a) : super(D.now() + off); } static now() { return D.now() + off; } }
      window.Date = F; })();` });
  }
  await send('Page.navigate', { url });
  const ready = waitFor
    ? `document.readyState === 'complete' && !!document.querySelector(${JSON.stringify(waitFor)})`
    : `document.readyState === 'complete' && !document.querySelector('[aria-busy="true"],[data-state="loading"]') && !/Loading|Reading last night/.test(document.body?.innerText ?? '')`;
  for (let i = 0; i < 60 && !(await evaluate(ready)); i++) await sleep(250);
  // a --wait-for that never matched shot the loading state (or a wrong selector): the run fails (retro 039)
  const waitMissed = !!waitFor && !(await evaluate(ready));
  await sleep(500); // let fonts/layout settle
  // finite entry animations end before the shot (retro 044: the login's .oc-intro ends at ~1370 ms; capped at 5 s)
  await evaluateUser(`Promise.race([Promise.all(document.getAnimations().filter((a) => a.effect?.getComputedTiming().endTime !== Infinity).map((a) => a.finished.catch(() => 0))), new Promise((r) => setTimeout(r, 5000))]).then(() => 0)`);
  let evalResult;
  if (evalJs) { evalResult = await evaluateUser(evalJs); await sleep(500); } // let the page react to what the snippet did
  const measured = measure ? await evaluate(`[...document.querySelectorAll(${JSON.stringify(measure)})].map((el) => { const b = el.getBoundingClientRect();
    return { selector: ${JSON.stringify(measure)}, left: Math.round(b.left * 10) / 10, right: Math.round(b.right * 10) / 10, top: Math.round(b.top * 10) / 10, width: Math.round(b.width * 10) / 10 }; })`) : undefined;

  const report = await evaluate(`(() => {
    const vw = document.documentElement.clientWidth, sw = document.documentElement.scrollWidth;
    const overflowing = [...document.querySelectorAll('body *')]
      .filter((el) => { const b = el.getBoundingClientRect(); return b.width > 0 && b.right > vw + 1; })
      // a fixed element and everything inside it cannot scroll the page (the login ghost mark hangs off the corner)
      .filter((el) => { for (let p = el; p; p = p.parentElement) { if (getComputedStyle(p).position === 'fixed') return false; } return true; })
      // content inside an intended horizontal scroller (overflow-x auto/scroll) is not page overflow
      .filter((el) => { for (let p = el.parentElement; p; p = p.parentElement) { const o = getComputedStyle(p).overflowX; if (o === 'auto' || o === 'scroll') return false; } return true; })
      .slice(0, 8).map((el) => el.tagName.toLowerCase() + (typeof el.className === 'string' && el.className ? '.' + el.className.split(' ')[0] : '') + ' right=' + Math.round(el.getBoundingClientRect().right));
    // Next's own error boundary is not a page under test: a shot of it must fail, not pass as a layout
    const boundary = /This page couldn.t load|Application error: a (client|server)-side exception/i.test(document.body?.innerText ?? '');
    // D6 (docs/design/v4/decisions.md D71): at most one ink Primary button per view. Primary role = ${PRIMARY_SELECTORS}.
    const primaries = [...document.querySelectorAll(${JSON.stringify(PRIMARY_SELECTORS)})]
      .filter((el) => el.checkVisibility ? el.checkVisibility({ visibilityProperty: true, opacityProperty: true }) : el.getClientRects().length > 0)
      .map((el) => (el.className.split(' ')[0] || el.tagName.toLowerCase()) + ':' + (el.textContent ?? '').trim().replace(/\\s+/g, ' ').slice(0, 40));
    // Text drawn on top of other text (retro 032 addendum: the pending-night hero): per-line boxes of every visible text node,
    // pairs from different nodes that overlap by >= 4 px both ways. Text under a fixed/sticky bar (the dock) is left out.
    // #158: under an open modal dialog only the dialog's own text is compared (the page behind its scrim is not read), and a bar is judged
    // pinned within the dialog: the fixed scrim around it does not make all of its text a bar
    const dialog = [...document.querySelectorAll('dialog[open], [role="dialog"][aria-modal="true"]')]
      .filter((el) => el.checkVisibility ? el.checkVisibility({ visibilityProperty: true, opacityProperty: true }) : el.getClientRects().length > 0).pop();
    const pinned = (el) => { for (let p = el; p && p !== dialog; p = p.parentElement) { const s = getComputedStyle(p).position; if (s === 'fixed' || s === 'sticky') return true; } return false; };
    // A line box is cut to what its clipping ancestors show (overflow other than visible, clip, clip-path): a screen-reader-only
    // span (1 px, overflow hidden) or a collapsed separator then has no box left.
    const clipOf = (el) => {
      let l = -Infinity, t = -Infinity, r = Infinity, b = Infinity;
      for (let p = el; p && p !== document.body && p !== document.documentElement; p = p.parentElement) {
        const s = getComputedStyle(p);
        if (s.overflowX !== 'visible' || s.overflowY !== 'visible' || (s.clip && s.clip !== 'auto') || (s.clipPath && s.clipPath !== 'none')) {
          const q = p.getBoundingClientRect(); l = Math.max(l, q.left); t = Math.max(t, q.top); r = Math.min(r, q.right); b = Math.min(b, q.bottom);
        }
      }
      return { l, t, r, b };
    };
    const boxes = [], broken = [], cut = [], out = [];
    // retro 071: words nobody can read have no overlap and no width of their own. The box that hides what does not fit; none inside a scroller or a
    // 1 px screen-reader-only span
    const hiderOf = (el) => {
      for (let p = el; p && p !== document.body; p = p.parentElement) {
        const o = getComputedStyle(p).overflowX, q = p.getBoundingClientRect();
        if (o === 'auto' || o === 'scroll') return null;
        if (o === 'hidden' || o === 'clip') return q.width <= 1 && q.height <= 1 ? null : q;
      }
      return null;
    };
    // retro 072: the nearest box a text is drawn on (a fill, a shadow or a side border). None for svg, for text placed by hand (absolute), or inside
    // anything that scrolls or hides (a screen-reader-only span too; "cut" names what a box hides)
    const clear = (c) => c === 'transparent' || (c.startsWith('rgba(') && c.endsWith(', 0)')) || c.endsWith('/ 0)');
    const boxOf = (el) => {
      if (el.closest('svg')) return null;
      for (let p = el; p && p !== document.body; p = p.parentElement) {
        const s = getComputedStyle(p);
        if (s.overflowX !== 'visible' || s.overflowY !== 'visible') return null;
        if (!clear(s.backgroundColor) || s.backgroundImage !== 'none' || s.boxShadow !== 'none' || (parseFloat(s.borderLeftWidth) > 0 && !clear(s.borderLeftColor))) return p;
        if (s.position === 'absolute' || s.position === 'fixed') return null;
      }
      return null;
    };
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    for (let n = walker.nextNode(), k = 0; n; n = walker.nextNode(), k++) {
      const el = n.parentElement;
      if (!el || !n.textContent.trim()) continue;
      if (el.checkVisibility && !el.checkVisibility({ visibilityProperty: true, opacityProperty: true })) continue;
      const range = document.createRange(); range.selectNodeContents(n);
      // before the pinned test: the tab bar counts here. 2 px sideways; half a line up or down, because a line box is taller than its letters
      const own = boxOf(el), o = own?.getBoundingClientRect();
      if (o && o.width > 0 && [...range.getClientRects()].some((q) => q.width > 0 && (q.left < o.left - 2 || q.right > o.right + 2 || q.top + q.height / 2 < o.top || q.bottom - q.height / 2 > o.bottom)))
        out.push(n.textContent.trim().replace(/\\s+/g, ' ').slice(0, 40) + ' out of ' + own.tagName.toLowerCase() + '.' + String(own.className).split(' ')[0]);
      if (pinned(el)) continue;
      const clip = clipOf(el);
      const full = range.getBoundingClientRect(), hider = hiderOf(el);
      // a letter or a digit: the "·" between two facts is clipped at a line's start on purpose
      if (hider && /[\\p{L}\\p{N}]/u.test(n.textContent) && (full.left < hider.left - 2 || full.right > hider.right + 2)) cut.push(n.textContent.trim().slice(0, 40));
      // a word on 3 lines or more, or on 2 without a hyphen, a dash, a slash or the browser's own hyphens
      for (const m of n.textContent.matchAll(/\\S+/g)) {
        const w = document.createRange(); w.setStart(n, m.index); w.setEnd(n, m.index + m[0].length);
        const lines = new Set([...w.getClientRects()].filter((q) => q.width > 0).map((q) => Math.round(q.top))).size;
        if (lines > 2 || (lines === 2 && getComputedStyle(el).hyphens !== 'auto' && !/[-–/]/.test(m[0]) && !m[0].includes(String.fromCharCode(0xad)))) broken.push(m[0].slice(0, 30));
      }
      if (dialog && !dialog.contains(el)) continue;
      for (const q of range.getClientRects()) {
        const l = Math.max(q.left, clip.l), r = Math.min(q.right, clip.r), top = Math.max(q.top, clip.t), b = Math.min(q.bottom, clip.b);
        if (r - l > 2 && b - top > 2) boxes.push({ k, t: n.textContent.trim().replace(/\\s+/g, ' ').slice(0, 50), l, r, top: top + scrollY, b: b + scrollY });
      }
    }
    const overlaps = [];
    for (let i = 0; i < boxes.length && overlaps.length < 20; i++) for (let j = i + 1; j < boxes.length && overlaps.length < 20; j++) {
      const a = boxes[i], c = boxes[j];
      if (a.k === c.k) continue;
      if (Math.min(a.r, c.r) - Math.max(a.l, c.l) >= 4 && Math.min(a.b, c.b) - Math.max(a.top, c.top) >= 4)
        overlaps.push(JSON.stringify(a.t) + ' @' + Math.round(a.l) + ',' + Math.round(a.top) + ' x ' + JSON.stringify(c.t) + ' @' + Math.round(c.l) + ',' + Math.round(c.top));
    }
    return { viewport: vw, scrollWidth: sw, height: document.documentElement.scrollHeight, overflowing, boundary, primaries, overlaps, broken, cut, out };
  })()`);
  // One px off and back, so Chrome draws again: headless Chrome could hand over an OLD frame of a page that just fits the window (retro 076:
  // Eten on the stub stack showed "Zoeken" chosen with the white ground still under "Beschrijven", also after a click on "Snel"; two small
  // test pages did not show it, so what sets it off is not known).
  await metrics(Math.min(report.height, 8000) + 1);
  await evaluateUser('new Promise((r) => { requestAnimationFrame(() => requestAnimationFrame(r)); setTimeout(r, 1000); }).then(() => 0)');
  await metrics(Math.min(report.height, 8000));
  await evaluateUser('new Promise((r) => { requestAnimationFrame(() => requestAnimationFrame(r)); setTimeout(r, 1000); }).then(() => 0)');
  const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true });
  const expectMissed = !!expectCss && !(await evaluate(`!!document.querySelector(${JSON.stringify(expectCss)})`));
  const u = new URL(url);
  const slug = name ?? ((u.pathname + u.search).replace(/[^a-z0-9]+/gi, '-').replace(/^-|-$/g, '') || 'root');
  const png = join(outDir, `${slug}-${width}-${scheme}.png`);
  writeFileSync(png, Buffer.from(shot.result.data, 'base64'));
  ws.close();
  await fetch(`http://127.0.0.1:${port}/json/close/${target.id}`).catch(() => {});
  return { url, width, scheme, viewport: report.viewport, scrollWidth: report.scrollWidth, scrollHeight: report.height, overflowing: report.overflowing, errorBoundary: report.boundary, d6Primary: report.primaries.length, d6Buttons: report.primaries, overlaps: report.overlaps, broken: report.broken, cut: report.cut, out: report.out, png, waitMissed, expectMissed,
    ...(evalJs ? { eval: evalResult ?? null } : {}), ...(measure ? { measure: measured } : {}) };
}

let overflow = false;
let boundary = false;
let d6Over = false;
let overlapFound = false;
let waitFailed = false;
const found = []; // the pictures with a finding, named in the closing PICTURES line
const strictOverlap = args.includes('--strict-overlap'); // exit 1 when text overlaps text
for (const width of widths) for (const scheme of schemes) {
  const r = await shoot(width, scheme);
  if (r.scrollWidth > r.viewport) overflow = true;
  if (r.waitMissed) {
    waitFailed = true;
    console.error(`WAIT-FOR never matched: ${waitFor} (${width} ${scheme}); the PNG is the loading state or the selector is wrong. ${r.png}`);
  }
  if (r.expectMissed) {
    waitFailed = true;
    console.error(`EXPECT not on the page at the shot: ${expectCss} (${width} ${scheme}). ${r.png}`);
  }
  if (r.errorBoundary) {
    boundary = true;
    console.error(`screenshot: ${url} at ${width} px (${scheme}) shows Next's error page ("This page couldn't load" / "Application error"), not the page: fix the page or its fixtures (a contract field missing?). ${r.png}`);
  }
  console.log(JSON.stringify(r));
  // the standard D6 line: one per width x scheme, so a run reads "D6 /week 1440 dark primary=1"
  const route = new URL(url).pathname + new URL(url).search;
  console.log(`D6 ${route} ${width} ${scheme} primary=${r.d6Primary}${r.d6Primary > 1 ? ` OVER (max 1): ${r.d6Buttons.join(' | ')}` : ''}`);
  if (r.d6Primary > 1) d6Over = true;
  // OVERLAP and WORDS only with a finding: between rows of zeros nobody read them (retro 073)
  if (r.overlaps.length) {
    overlapFound = true;
    console.log(`OVERLAP ${route} ${width} ${scheme} n=${r.overlaps.length}: ${r.overlaps.join(' | ')}`);
  }
  // words broken in pieces, text cut off by its box and text outside the button, track or card it stands on
  const words = [...r.broken, ...r.cut, ...r.out];
  if (words.length) console.log(`WORDS ${route} ${width} ${scheme} broken=${r.broken.length} cut=${r.cut.length} out=${r.out.length}: ${words.join(' | ')}`);
  if (r.overlaps.length || words.length || r.waitMissed || r.expectMissed || r.errorBoundary || r.scrollWidth > r.viewport) found.push(r.png.split('/').pop());
}
cleanup();
// always, and last: no such line = the run did not get here
console.log(`PICTURES ${widths.length * schemes.length}, with a finding ${found.length}${found.length ? ': ' + found.join(' ') : ''}`);
// D6 over the limit is reported on the D6 line; it fails the run only with --strict-d6 (some views legitimately show state-dependent buttons).
process.exit(overflow || boundary || waitFailed || (strictD6 && d6Over) || (strictOverlap && overlapFound) ? 1 : 0);
