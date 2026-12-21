"use client";

import { useEffect, useId, useRef, useState, useSyncExternalStore, type KeyboardEvent } from "react";
import {
  HANDS,
  HEAD,
  MUSCLES,
  PARTS,
  SHAPES,
  SILHOUETTE,
  ZOOM_REGIONS,
  partInfo,
  partName,
  regionById,
  regionFor,
  type Region,
  type Shape,
  type View,
} from "./body-parts";
import type { Box } from "./body-geometry";
import type { BodyKind, BodySeverity, OpenPart, TodayEntry } from "@/lib/api";
import { Note } from "@/components/Note";
import { useT } from "@/components/i18n/LangProvider";
import { formatDayShort, formatWeekdayShort } from "@/lib/format";
import { T } from "@/lib/i18n";
import { flagNote, painFooter } from "@/lib/painCopy";
import "./body-map.css";

/** What the map draws for one part: today's rating wins over an open complaint from an earlier day. */
interface Mark {
  kind: BodyKind;
  severity: BodySeverity;
  /** Onset date (ISO), null when the part was first rated today. */
  since: string | null;
}

const KINDS: BodyKind[] = ["STIFF", "SORE", "PAIN"];
const SEVERITIES: BodySeverity[] = ["MILD", "MODERATE", "BAD"];
const lc = (s: string) => s.toLowerCase();

/** Marks per part id: open complaints first, then today's ratings over them (answer-only rows keep the open mark). */
export function buildMarks(entries: TodayEntry[], open: OpenPart[]): Record<string, Mark> {
  const marks: Record<string, Mark> = {};
  for (const o of open) marks[o.part] = { kind: o.kind, severity: o.severity, since: o.since };
  for (const e of entries) {
    if (e.kind && e.severity) marks[e.part] = { kind: e.kind, severity: e.severity, since: marks[e.part]?.since ?? null };
  }
  return marks;
}

/** "Thu 19 Nov" / "do 19 nov" for an ISO date; anything else is shown as given. */
function sinceLabel(since: string | null): string {
  if (!since) return T().home.map.sinceToday;
  if (!/^\d{4}-\d{2}-\d{2}$/.test(since)) return since;
  return `${formatWeekdayShort(since)} ${formatDayShort(since)}`;
}

interface Props {
  /** Today's rows (ADR 0009 `Body.today`). */
  entries: TodayEntry[];
  /** Open complaints (`Body.open`), shown as marked even when not rated today. */
  open?: OpenPart[];
  /** Called with the new rating. Resolve to `false` to keep the picker open (save failed); anything else closes it. */
  onRate?: (part: string, kind: BodyKind, severity: BodySeverity) => Promise<boolean | void> | boolean | void;
  /** Clears today's rating of a part. Same resolve contract as `onRate`. */
  onClear?: (part: string) => Promise<boolean | void> | boolean | void;
  /**
   * Selection mode (the journal's "Where?"): a tap on a muscle toggles it through `onToggle` instead of opening the rating
   * picker; no kind, severity or Save. `selected` are the picked part ids. Omitted = the rating map, unchanged.
   */
  pick?: { selected: string[]; onToggle: (part: string) => void };
  /** A save is in flight: the picker buttons are disabled. */
  busy?: boolean;
  /** Message shown in the picker after a save resolved to `false`. */
  error?: string | null;
  /** Parts with a follow-up due: drawn with a dashed ring. */
  highlight?: string | string[];
  /** Show the mandated footer under a flag note. The home passes false when the patterns block shows it already. */
  flagFooter?: boolean;
  /** Show the "Marked" direct labels next to the figure. */
  labels?: boolean;
  /** Start zoomed into this region (prototype screenshots: `?zoom=back-shoulder-right`). */
  initialZoom?: string;
  /** Extra class on the root, for per-direction sizing and placement. */
  className?: string;
  heading?: string;
  headingLevel?: 2 | 3;
}

const noop = () => {};
const overlaps = (a: Box, b: Box) => a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y;
const describe = (e: Mark | undefined) => {
  const h = T().home;
  return e ? `${h.kind[e.kind]}, ${h.severity[e.severity]}` : h.map.nothingMarked;
};
const SEV_N: Record<BodySeverity, number> = { MILD: 1, MODERATE: 2, BAD: 3 };
const word = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** Overview figure: about 1.5 px per drawing unit at phone width. Zoom: as big as the 328 x 560 px window allows. */
const OVERVIEW_PX = 1.5;
export const ZOOM_MAX_W = 328;
export const ZOOM_MAX_H = 560;
export const zoomScale = (r: Region) => Math.min(ZOOM_MAX_W / r.box.w, ZOOM_MAX_H / r.box.h);

const WIDE = "(min-width: 64rem)";
const hasMq = () => typeof window !== "undefined" && typeof window.matchMedia === "function";
const subscribeWide = (cb: () => void) => {
  if (!hasMq()) return () => {};
  const mq = window.matchMedia(WIDE);
  mq.addEventListener("change", cb);
  return () => mq.removeEventListener("change", cb);
};
const getWide = () => hasMq() && window.matchMedia(WIDE).matches;

/** Kind patterns (stiff = lines, pain = dots, sore = plain) for one scale, per severity so the mark contrasts. */
function Patterns({ prefix, px }: { prefix: string; px: number }) {
  const s = 5.5 / px; // about 5.5 px between marks at any zoom
  const w = 1.1 / px;
  return (
    <>
      {[1, 2, 3].map((n) => (
        <g key={n}>
          <pattern id={`${prefix}-stiff-${n}`} patternUnits="userSpaceOnUse" width={s} height={s} patternTransform="rotate(45)">
            <line x1={0} y1={0} x2={0} y2={s} className={`bm-mark-${n}`} strokeWidth={w * 1.3} />
          </pattern>
          <pattern id={`${prefix}-pain-${n}`} patternUnits="userSpaceOnUse" width={s} height={s}>
            <circle cx={s / 2} cy={s / 2} r={w * 1.25} className={`bm-dot-${n}`} />
          </pattern>
        </g>
      ))}
    </>
  );
}

/** A 16 px sample of how a logged part is drawn: fill = severity, pattern = kind, outline weight = severity. */
function Swatch({ entry, prefix }: { entry: Mark; prefix: string }) {
  const n = SEV_N[entry.severity];
  return (
    <svg className="bm-swatch" viewBox="0 0 18 18" aria-hidden="true">
      <rect x={2} y={2} width={14} height={14} rx={4} className="bm-swatch-fill" data-severity={lc(entry.severity)} />
      {entry.kind !== "SORE" && <rect x={2} y={2} width={14} height={14} rx={4} fill={`url(#${prefix}-sw-${lc(entry.kind)}-${n})`} />}
      <rect x={2} y={2} width={14} height={14} rx={4} className="bm-swatch-line" data-severity={lc(entry.severity)} />
    </svg>
  );
}

/**
 * Front and back figure with the 70 parts of the ADR 0009 catalogue, left and right. Two levels: a tap on the overview zooms
 * into its region (shoulder, thigh, ...), where every muscle is at least 44 px; a tap there opens the picker
 * (kind + severity). From 64rem a click on a muscle zooms and opens it in one go. Keyboard: one stop per region,
 * Enter zooms, then the region's muscles are buttons under the zoomed figure. A list of every part is the full
 * screen-reader and keyboard fallback.
 */
export function BodyMap({
  entries,
  open: openParts = [],
  onRate = noop,
  onClear = noop,
  pick,
  busy = false,
  error = null,
  highlight,
  labels = true,
  flagFooter = true,
  initialZoom,
  className = "",
  heading,
  headingLevel = 2,
}: Props) {
  const h = useT().home;
  const m = h.map;
  const log = buildMarks(entries, openParts);
  const todayRated = new Set(entries.filter((e) => e.kind).map((e) => e.part));
  const [failed, setFailed] = useState(false);
  const startRegion = initialZoom ? regionById(initialZoom) : undefined;
  const [view, setView] = useState<View>(startRegion?.view ?? "back");
  const [zoom, setZoom] = useState<string | null>(startRegion?.id ?? null);
  const [open, setOpen] = useState<string | null>(null);
  const [kind, setKind] = useState<BodyKind | null>(null);
  const [severity, setSeverity] = useState<BodySeverity | null>(null);
  const [hover, setHover] = useState<string | null>(null);
  const [focusRegion, setFocusRegion] = useState<string | null>(null);
  const wide = useSyncExternalStore(subscribeWide, getWide, () => false);
  const pickerHeading = useRef<HTMLHeadingElement>(null);
  const zoomHeading = useRef<HTMLParagraphElement>(null);
  const pendingFocus = useRef<"zoom" | "picker" | null>(null);
  const openNow = useRef<string | null>(null); // the part whose picker is open right now, for a save that settles later
  const trigger = useRef<string | null>(null); // selector of the control that opened the picker, to give focus back
  const root = useRef<HTMLElement>(null);
  const flagged = openParts.filter((o) => o.flags.length > 0);
  const uid = useId().replace(/[^a-z0-9]/gi, "");
  const H = headingLevel === 2 ? "h2" : "h3";
  const picked = new Set(pick?.selected ?? []);
  const highlights = new Set(Array.isArray(highlight) ? highlight : highlight ? [highlight] : []);
  const region = zoom ? regionById(zoom) : undefined;

  useEffect(() => {
    openNow.current = open;
  }, [open]);

  useEffect(() => {
    if (pendingFocus.current === "picker") pickerHeading.current?.focus();
    else if (pendingFocus.current === "zoom") zoomHeading.current?.focus();
    pendingFocus.current = null;
  });

  function zoomTo(r: Region, then: "zoom" | "picker" = "zoom") {
    setZoom(r.id);
    setView(r.view);
    pendingFocus.current = then;
  }

  function openPart(id: string, inView?: View) {
    if (busy) return; // a save is in flight: its outcome belongs to the part that is open
    const r = region?.parts.includes(id) ? region : regionFor(id, inView);
    if (pick) {
      if (r && r.id !== zoom) zoomTo(r, "zoom");
      pick.onToggle(id);
      return;
    }
    if (r && r.id !== zoom) zoomTo(r, "picker");
    const e = log[id];
    setKind(e?.kind ?? null); // a part without a rating opens with nothing chosen (BL-262)
    setSeverity(e?.severity ?? null);
    setFailed(false);
    setOpen(id);
    pendingFocus.current = "picker";
    const from = document.activeElement;
    trigger.current = from instanceof HTMLElement ? (from.dataset.listPart ? `[data-list-part="${id}"]` : from.dataset.markedPart ? `[data-marked-part="${id}"]` : from.dataset.chip ? `[data-chip="${id}"]` : null) : null;
  }

  /** Closes the picker and gives focus back to what opened it (the chip, a Marked row or a list button; else the first that exists). */
  function closePicker(id: string | null) {
    setOpen(null);
    if (!id) return;
    const from = trigger.current;
    trigger.current = null;
    requestAnimationFrame(() => {
      const scope = root.current ?? document;
      const find = (sel: string) => scope.querySelector<HTMLElement>(sel);
      (from ? find(from) : null)?.focus();
      if (from && document.activeElement === find(from)) return;
      (find(`#${uid}-chips [data-chip="${id}"]`) ?? find(`[data-marked-part="${id}"]`) ?? find(`[data-list-part="${id}"]`))?.focus();
    });
  }

  function wholeBody() {
    const was = zoom;
    setZoom(null);
    setOpen(null);
    setHover(null);
    if (was) requestAnimationFrame(() => document.querySelector<SVGElement>(`[data-region-stop="${uid}-${was}"]`)?.focus());
  }

  async function settle(run: () => Promise<boolean | void> | boolean | void, id: string) {
    setFailed(false);
    const ok = await run();
    if (openNow.current !== id) return; // another part was opened meanwhile: this outcome is not its
    if (ok === false) setFailed(true);
    else closePicker(id);
  }

  function save() {
    if (open && kind && severity && !busy) void settle(() => onRate(open, kind, severity), open);
  }

  function clear() {
    if (open && !busy) void settle(() => onClear(open), open);
  }

  /** A tap on a drawn muscle. */
  function tap(s: Shape) {
    if (region) {
      if (region.parts.includes(s.id)) openPart(s.id);
      return;
    }
    const r = regionFor(s.id, s.view);
    if (!r) return;
    if (wide || r.parts.length === 1) openPart(s.id, s.view);
    else zoomTo(r);
  }

  function regionKey(ev: KeyboardEvent, r: Region) {
    if (ev.key === "Enter" || ev.key === " ") {
      ev.preventDefault();
      if (r.parts.length === 1) openPart(r.parts[0], r.view);
      else zoomTo(r);
    }
  }

  const marked = PARTS.filter((p) => log[p.id]);
  const shown = hover ?? (focusRegion ? null : open);

  const shapeEls = (v: View, prefix: string, inZoom: Region | undefined) =>
    SHAPES.filter((s) => s.view === v && (!inZoom || overlaps(s.box, inZoom.box))).map((s, i) => {
      const e = log[s.id];
      const member = inZoom ? inZoom.parts.includes(s.id) : true;
      const n = e ? SEV_N[e.severity] : 0;
      const inFocus = !inZoom && focusRegion ? regionById(focusRegion)?.parts.includes(s.id) && regionById(focusRegion)?.view === v : false;
      return (
        <g
          key={`${s.id}-${i}`}
          className="bm-muscle"
          data-part={s.id}
          data-severity={e ? lc(e.severity) : undefined}
          data-kind={e ? lc(e.kind) : undefined}
          data-dim={!member || undefined}
          data-open={open === s.id || undefined}
          data-picked={picked.has(s.id) || undefined}
          data-hover={hover === s.id || undefined}
          data-highlight={highlights.has(s.id) || undefined}
          data-focus={inFocus || undefined}
          onClick={member ? () => tap(s) : undefined}
          onPointerEnter={member ? () => setHover(s.id) : undefined}
          onPointerLeave={member ? () => setHover((h) => (h === s.id ? null : h)) : undefined}
        >
          <path d={s.d} className="bm-fill" />
          {s.fibres.map((d, k) => (
            <path key={k} d={d} className="bm-fibre" />
          ))}
          {e && e.kind !== "SORE" && member && <path d={s.d} className="bm-kind" fill={`url(#${prefix}-${lc(e.kind)}-${n})`} />}
          <path d={s.d} className="bm-line" />
        </g>
      );
    });

  const silhouette = (
    <g className="bm-skin" aria-hidden="true">
      <path d={HEAD} />
      <path d={SILHOUETTE} />
      {HANDS.map((d) => (
        <path key={d} d={d} />
      ))}
    </g>
  );

  const figure = (v: View) => {
    const prefix = `${uid}-${v}`;
    return (
      <figure className={`bm-figure bm-fig-${v}`} data-active={view === v || undefined}>
        <svg viewBox="10 4 180 434" className="bm-svg" role="group" aria-label={m.figureLabel(v)}>
          <defs>
            <Patterns prefix={prefix} px={OVERVIEW_PX} />
          </defs>
          {silhouette}
          <g aria-hidden="true">{shapeEls(v, prefix, undefined)}</g>
          {ZOOM_REGIONS.filter((r) => r.view === v).map((r) => {
            const hits = r.parts.filter((p) => log[p]);
            return (
              <rect
                key={r.id}
                x={r.box.x + 2}
                y={r.box.y + 2}
                width={r.box.w - 4}
                height={r.box.h - 4}
                rx={4}
                className="bm-region-stop"
                data-region-stop={`${uid}-${r.id}`}
                role="button"
                tabIndex={0}
                aria-label={`${r.name}: ${pick ? m.selectedCount(r.parts.filter((p) => picked.has(p)).length) : hits.length ? hits.map((p) => `${partName(p)} ${describe(log[p])}`).join("; ") : m.nothingMarked}`}
                onFocus={() => setFocusRegion(r.id)}
                onBlur={() => setFocusRegion((f) => (f === r.id ? null : f))}
                onKeyDown={(ev) => regionKey(ev, r)}
              />
            );
          })}
        </svg>
        <figcaption className="bm-caption">
          <span aria-hidden="true">{v === "front" ? "R" : "L"}</span>
          {v === "front" ? m.front : m.back}
          <span aria-hidden="true">{v === "front" ? "L" : "R"}</span>
        </figcaption>
      </figure>
    );
  };

  const zoomFigure = (r: Region) => {
    const prefix = `${uid}-z`;
    const { x, y, w, h } = r.box;
    return (
      <figure className="bm-zoom" style={{ ["--ar" as string]: `${w / h}` }}>
        <svg viewBox={`${x} ${y} ${w} ${h}`} className="bm-svg" aria-hidden="true" key={r.id}>
          <defs>
            <Patterns prefix={prefix} px={zoomScale(r)} />
          </defs>
          {silhouette}
          {shapeEls(r.view, prefix, r)}
        </svg>
      </figure>
    );
  };

  const readout = shown ? `${partName(shown)}${partInfo(shown)?.plain ? ` (${partInfo(shown)?.plain})` : ""}: ${describe(log[shown])}` : "";
  const ZH = headingLevel === 2 ? "h3" : "h4";

  return (
    <section
      ref={root}
      className={`bm ${className}`}
      aria-labelledby={`${uid}-h`}
      data-zoomed={zoom ? "" : undefined}
      onKeyDown={(e) => {
        if (e.key !== "Escape") return;
        // Escape closes the picker first (focus goes back to what opened it), then the zoom.
        if (open) {
          if (!busy) closePicker(open);
        } else if (zoom) wholeBody();
      }}
    >
      <svg className="bm-defs" aria-hidden="true" focusable="false">
        <defs>
          <Patterns prefix={`${uid}-sw`} px={1} />
          {/* v2 §7 SeverityMark on the map: matig = a diagonal ink hatch (licht = outline, ernstig = solid ink). */}
          <pattern id="bm-hatch" width="4" height="4" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
            <rect width="4" height="4" className="bm-hatch-bg" />
            <rect width="1.8" height="4" className="bm-hatch-ink" />
          </pattern>
        </defs>
      </svg>
      <div className="bm-head-row">
        <H id={`${uid}-h`} className="bm-title">{heading ?? m.heading}</H>
        {!zoom && (
          <div className="bm-switch" role="group" aria-label={m.view}>
            {(["front", "back"] as View[]).map((v) => (
              <button key={v} type="button" aria-pressed={view === v} onClick={() => setView(v)}>
                {v === "front" ? m.front : m.back}
              </button>
            ))}
          </div>
        )}
      </div>

      <div className="bm-stage">
        <div className="bm-figures-col">
          {region ? (
            <div className="bm-zoomed">
              <div className="bm-zoom-bar">
                <button type="button" className="bm-whole" onClick={wholeBody}>
                  <span aria-hidden="true">&larr;</span> {m.wholeBody}
                </button>
                <ZH className="bm-zoom-title" ref={zoomHeading} tabIndex={-1}>{region.name}</ZH>
              </div>
              {zoomFigure(region)}
              <ul className="bm-chips" id={`${uid}-chips`} aria-label={m.musclesIn(region.name)}>
                {region.parts.map((id) => {
                  const p = partInfo(id);
                  const e = log[id];
                  return (
                    <li key={id}>
                      <button
                        type="button"
                        data-chip={id}
                        aria-pressed={pick ? picked.has(id) : open === id}
                        className="bm-chip"
                        onClick={() => openPart(id)}
                        onPointerEnter={() => setHover(id)}
                        onPointerLeave={() => setHover((h) => (h === id ? null : h))}
                        onFocus={() => setHover(id)}
                        onBlur={() => setHover((h) => (h === id ? null : h))}
                      >
                        {e ? <Swatch entry={e} prefix={uid} /> : <span className="bm-swatch" data-picked={picked.has(id) || undefined} aria-hidden="true" />}
                        <span className="bm-chip-name">{p?.name}</span>
                        <span className="bm-chip-state">{pick ? (picked.has(id) ? m.selectedState : p?.plain ?? "") : e ? describe(e) : p?.plain ?? ""}</span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            </div>
          ) : (
            <>
              <p className="bm-hint">
                {pick ? (wide ? m.hintPickWide : m.hintPickNarrow) : wide ? m.hintWide : m.hintNarrow}
              </p>
              <div className="bm-figures">
                {figure("front")}
                {figure("back")}
              </div>
              <p className="bm-readout" aria-hidden="true">{readout || " "}</p>
            </>
          )}
        </div>

        <div className="bm-side">
          {pick ? (
            <div className="bm-marked bm-picked">
              <p className="bm-marked-title">{m.selected}</p>
              {picked.size === 0 ? (
                <p className="bm-none">{m.nothingSelected}</p>
              ) : (
                <ul>
                  {PARTS.filter((p) => picked.has(p.id)).map((p) => (
                    <li key={p.id}>
                      <button type="button" className="bm-marked-item" onClick={() => pick.onToggle(p.id)} aria-label={m.removeLabel(p.name)}>
                        <span className="bm-swatch" data-picked aria-hidden="true" />
                        <span className="bm-marked-name">{p.name}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          ) : open ? (
            <div className="bm-picker" role="group" aria-labelledby={`${uid}-p`}>
              <h3 id={`${uid}-p`} ref={pickerHeading} tabIndex={-1} className="bm-picker-title">
                {partName(open)}
                {partInfo(open)?.plain && <span className="bm-picker-plain">{partInfo(open)?.plain}</span>}
              </h3>
              <fieldset className="bm-choice">
                <legend>{m.howFeel}</legend>
                {KINDS.map((k) => (
                  <label key={k}>
                    <input type="radio" name={`${uid}-kind`} checked={kind === k} onChange={() => setKind(k)} />
                    <span>{word(h.kind[k])}</span>
                  </label>
                ))}
              </fieldset>
              <fieldset className="bm-choice">
                <legend>{m.howMuch}</legend>
                {SEVERITIES.map((s) => (
                  <label key={s}>
                    <input type="radio" name={`${uid}-sev`} checked={severity === s} onChange={() => setSeverity(s)} />
                    <span>{word(h.severity[s])}</span>
                  </label>
                ))}
              </fieldset>
              {failed && (
                <Note kind="error" role="alert">
                  {m.failedNote(error ?? m.couldNotSave)}
                </Note>
              )}
              <div className="bm-actions">
                <button type="button" className="bm-primary" onClick={save} disabled={busy || !kind || !severity}>{busy ? m.saving : failed ? m.tryAgain : m.save}</button>
                {todayRated.has(open) && <button type="button" onClick={clear} disabled={busy}>{m.notAnyMore}</button>}
                <button type="button" onClick={() => closePicker(open)} disabled={busy}>{m.cancel}</button>
              </div>
            </div>
          ) : (
            labels && (
              <div className="bm-marked">
                <p className="bm-marked-title">{m.marked}</p>
                {marked.length === 0 ? (
                  <p className="bm-none">{m.markedNone}</p>
                ) : (
                  <ul>
                    {marked.map((p) => (
                      <li key={p.id}>
                        <button
                          type="button"
                          onClick={() => openPart(p.id)}
                          data-marked-part={p.id}
                          className="bm-marked-item"
                          onPointerEnter={() => setHover(p.id)}
                          onPointerLeave={() => setHover((h) => (h === p.id ? null : h))}
                        >
                          <Swatch entry={log[p.id]} prefix={uid} />
                          <span className="bm-marked-name">{p.name}</span>
                          <span className="bm-marked-meta">
                            {m.markedMeta(describe(log[p.id]), sinceLabel(log[p.id].since))}
                          </span>
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
                <p className="bm-key">{m.key}</p>
              </div>
            )
          )}
          {flagged.length > 0 && (
            <div className="bm-flags">
              {flagged.map((o) => (
                <p key={o.part} className="bm-flag" data-part={o.part}>
                  {flagNote(partName(o.part), o.flags)}
                </p>
              ))}
              {flagFooter && <p className="bm-flag-footer">{painFooter()}</p>}
            </div>
          )}
        </div>
      </div>

      <details className="bm-list">
        <summary>{m.listSummary(PARTS.length)}</summary>
        <ul>
          {MUSCLES.map((mu) => (
            <li key={mu.key} className="bm-list-row" data-single={mu.single || undefined}>
              <span className="bm-list-name">
                {mu.name}
                {mu.plain && <span className="bm-list-plain"> ({mu.plain})</span>}
              </span>
              {(mu.single ? [null] : (["left", "right"] as const)).map((side) => {
                const id = side ? `${mu.key}-${side}` : mu.key;
                return (
                  <button key={id} type="button" data-list-part={id} aria-label={`${partName(id)}: ${pick ? (picked.has(id) ? m.selectedState : m.notSelectedState) : describe(log[id])}`} aria-pressed={pick ? picked.has(id) : undefined} onClick={() => openPart(id)}>
                    {side ? (side === "left" ? m.left : m.right) : pick ? m.select : m.mark}
                    {pick && picked.has(id) && <span className="bm-list-state"> &middot; {m.selectedState}</span>}
                    {!pick && log[id] && <span className="bm-list-state"> &middot; {describe(log[id])}</span>}
                  </button>
                );
              })}
            </li>
          ))}
        </ul>
      </details>
    </section>
  );
}
