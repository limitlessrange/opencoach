"use client";

import { Fragment, useLayoutEffect, useRef, useState, type CSSProperties } from "react";
import type { Rich } from "@/lib/status";

/** V5-1 amendment (docs/design/v5/system.md §7 item 4): the numeral steps down by 8 % while it wraps, never below 70 % of `stat`. */
export const TILE_STEP = 0.08;
export const TILE_FLOOR = 0.7;

/** The next scale after one more step down (1 → 0.92 → 0.84 → 0.76 → 0.7). */
export const stepDown = (scale: number): number => Math.max(TILE_FLOOR, Math.round((scale - TILE_STEP) * 100) / 100);

/**
 * The scale at which `fits(scale)` first holds, from 1 down in steps, floored at 70 %. `fits` measures the value on one line.
 */
export function fitScale(fits: (scale: number) => boolean): number {
  let scale = 1;
  while (!fits(scale) && scale > TILE_FLOOR) scale = stepDown(scale);
  return scale;
}

/**
 * Two tiles side by side show ONE numeral size: the smaller step-down of the pair (never below the floor). `null` while no tile
 * has measured yet.
 */
export function sharedScale(scales: number[]): number | null {
  return scales.length === 0 ? null : Math.max(TILE_FLOOR, Math.min(1, ...scales));
}

// a plain or no-break space around the dot (the no-break space is built, never typed: it does not survive editors)
const NBSP = String.fromCharCode(0xa0);
const SEP = new RegExp(`[ ${NBSP}]*·[ ${NBSP}]*$`);

/** One part of a tile value; `ib` keeps D76's inline-block class (a part never splits). */
export interface TilePart {
  text: string;
  ib: boolean;
}

export interface TileSegments {
  /** the first part, the numeral line (`stat` size) */
  big: TilePart;
  /** the following parts, one secondary line each (ink2) */
  subs: TilePart[];
}

/**
 * A tile row's value as lines: its first part is the numeral line, each further part a secondary line. The list separators
 * (" · ", the Eten parts' trailing " ·", the Gewicht goal join) are what a one-line value needs; stacked lines drop them.
 * Marks (a metric or severity glyph) have no tile form: null, the caller falls back to the plain rich text.
 */
export function tileSegments(rich: Rich): TileSegments | null {
  const texts: TilePart[] = [];
  for (const p of rich) {
    if (typeof p === "string") {
      if (p.replace(SEP, "").trim() !== "") return null; // a plain run that is more than a separator: keep the rich text
      continue;
    }
    if ("b" in p) texts.push({ text: p.b, ib: false });
    else if ("ib" in p) texts.push({ text: p.ib.replace(SEP, ""), ib: true });
    else return null;
  }
  if (texts.length === 0) return null;
  return { big: texts[0], subs: texts.slice(1) };
}

/**
 * One tile's value (Eten, Gewicht on Today): the numeral line in `stat` (`num`: tabular), steps down while it would wrap and
 * stays on one line; at a large text size (`html[data-display="large"]`) the tiles stack at full width and the value may wrap
 * at full size. The secondary lines are ink2. The separators are kept in the DOM, hidden, so the text still reads as the row.
 * `onFit` reports this tile's own fitting scale; `shared` (the pair's minimum, from the parent) is what is drawn.
 */
export function TileValue({ seg, joined, shared = null, onFit }: { seg: TileSegments; joined: string; shared?: number | null; onFit?: (scale: number) => void }) {
  const ref = useRef<HTMLSpanElement>(null);
  const [own, setOwn] = useState(1);
  // still too wide at the floor ("1.299 kcal boven" on a 390 px phone): the value wraps at the floor size instead of clipping
  const [wrap, setWrap] = useState(false);
  // V5-2: a value with no digit ("Nog niets vandaag") is words, not a figure: it wraps at body size and never steps down, so it
  // neither clips nor pulls its neighbour's numeral down through the shared scale
  const words = !/\d/.test(seg.big.text);
  const scale = words ? 1 : (shared ?? own);
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const measure = () => {
      let fit = 1;
      let over = false;
      if (!words && document.documentElement.dataset.display !== "large") {
        const was = el.style.getPropertyValue("--tile-scale");
        el.style.whiteSpace = "nowrap"; // measure on one line, also while the wrap class is on (else it would flip back and forth)
        const fits = (s: number) => {
          el.style.setProperty("--tile-scale", String(s));
          return el.scrollWidth <= el.clientWidth;
        };
        fit = fitScale(fits);
        over = !fits(fit);
        el.style.whiteSpace = "";
        if (was === "") el.style.removeProperty("--tile-scale");
        else el.style.setProperty("--tile-scale", was);
      }
      setWrap(over);
      setOwn(fit);
      onFit?.(fit);
    };
    measure();
    if (typeof ResizeObserver === "undefined") return;
    const ro = new ResizeObserver(measure);
    ro.observe(el);
    return () => ro.disconnect();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- `onFit` is a stable setter wrapper; the value text is the trigger
  }, [joined, words]);
  return (
    <span className="v5-tile-val">
      <span ref={ref} className={`v5-tile-big num${seg.big.ib ? " v3-ib" : ""}${words ? " v5-tile-words" : ""}${wrap && !words ? " v5-tile-wrap" : ""}`} data-scale={scale} style={scale < 1 ? ({ "--tile-scale": scale } as CSSProperties) : undefined}>
        {seg.big.text}
      </span>
      {seg.subs.map((p, i) => (
        <Fragment key={i}>
          <span className="v5-tile-sep" aria-hidden="true">
            {" · "}
          </span>
          <span className={`v5-tile-sub${p.ib ? " v3-ib" : ""}`}>{p.text}</span>
        </Fragment>
      ))}
    </span>
  );
}
