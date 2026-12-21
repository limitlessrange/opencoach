// Pure helpers of the Energie day (ADR 0034 sections 4-6, design docs/design/energy/proposal.md section 3): local times, the age,
// durations, the chart's geometry and text alternative, the check's position. Every word comes from the caller's dictionary
// (`energy.words`); nothing here types a user-visible word.
import type { EnergyCategory, EnergyDay, EnergyIcon, EnergyItem, EnergyMoment, EnergyMomentEffect, EnergyOwnCategory } from "@/lib/api";
import { addDays } from "@/lib/dates";
import { fill } from "@/lib/planWords";

export type Words = Record<string, string>;

/** The sentence of a pattern card (ADR 0035 7.7 note): the energy words first, then the batteries words. Undefined when neither has it. */
export function patternSentence(energy: Words, batteries: Words, metric: string, valence: string): string | undefined {
  const key = `energy.patterns.${metric}.${valence}`;
  return energy[key] ?? batteries[key];
}

const pad = (n: number) => String(n).padStart(2, "0");

/** The person's local "HH:mm" of an instant (24 hours, whatever the browser's locale). */
export function hhmm(iso: string): string {
  const d = new Date(iso);
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** The instant of a local "HH:mm" on a local calendar date "YYYY-MM-DD", as ISO-8601 UTC. Null when the time is empty or malformed. */
export function composeAt(date: string, time: string): string | null {
  const m = /^(\d{2}):(\d{2})$/.exec(time);
  const d = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (!m || !d) return null;
  const at = new Date(Number(d[1]), Number(d[2]) - 1, Number(d[3]), Number(m[1]), Number(m[2]));
  return Number.isNaN(at.getTime()) ? null : at.toISOString();
}

/** Minutes of an instant since local midnight of `date` (can be below 0 or above 1440 for another day). */
export function minutesOfDay(iso: string, date: string): number {
  const d = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  const midnight = d ? new Date(Number(d[1]), Number(d[2]) - 1, Number(d[3])).getTime() : 0;
  return (new Date(iso).getTime() - midnight) / 60_000;
}

/** "rond 14:20". */
export const aroundTime = (w: Words, iso: string): string => fill(w["energy.at"], { time: hhmm(iso) });

/** "35 min geleden" / "2 uur geleden" from the server's whole minutes. */
export function ageText(w: Words, minutes: number): string {
  if (minutes < 60) return fill(w["energy.age.min"], { n: Math.max(0, Math.round(minutes)) });
  return fill(w["energy.age.hour"], { n: Math.round(minutes / 60) });
}

/** "30 min", "1 uur", "1 uur 30 min". */
export function durationText(w: Words, minutes: number): string {
  if (minutes < 60) return fill(w["energy.dur.min"], { n: minutes });
  if (minutes % 60 === 0) return fill(w["energy.dur.hour"], { n: minutes / 60 });
  return fill(w["energy.dur.hourMin"], { h: Math.floor(minutes / 60), m: minutes % 60 });
}

/** The nine durations of the moment sheet (design section 4.4): null = "Weet ik niet". */
export const DURATIONS: readonly (number | null)[] = [null, 15, 30, 45, 60, 90, 120, 180, 240];

/** The name of a moment's category: the fixed word or the own name (an own id the day does not list shows no name). */
export function categoryName(w: Words, m: Pick<EnergyMoment, "category" | "ownCategory">, own: readonly Pick<EnergyOwnCategory, "id" | "name">[]): string {
  if (m.category) return w[`energy.cat.${m.category}`] ?? m.category;
  return own.find((c) => c.id === m.ownCategory)?.name ?? "";
}

/** The check's question words move with the day: today or yesterday. */
export const isYesterday = (day: Pick<EnergyDay, "date">, today: string): boolean => day.date < today;

/** The 16:00 rule (ADR 0034 section 5.3): from 16:00 local an unanswered check sits under the number. */
export const checkIsDue = (now: Date): boolean => now.getHours() >= 16;

export const yesterdayOf = (date: string): string => addDays(date, -1);

/** The clock for event handlers (kept out of components: the purity rule is about render). */
export const nowMs = (): number => Date.now();

/** A new client id for a moment:a retry of the same write sends the same one. */
export function newMomentId(): string {
  const c = globalThis.crypto;
  if (c && typeof c.randomUUID === "function") return c.randomUUID();
  const b = new Uint8Array(16);
  if (c) c.getRandomValues(b);
  else for (let i = 0; i < 16; i++) b[i] = Math.floor(Math.random() * 256);
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

// ---- the chart ----

/** A gap of more than this between two points breaks the line (design section 3.3). */
export const GAP_MINUTES = 60;
/** Two markers closer than this (px) go into lanes: the 56 px hit area of a marker (36 px + 10 px each side) never covers another's. */
export const MARKER_CLEAR_PX = 56;
/** How far a lane-1 marker sits from the line (px): one hit area, so the areas of stacked markers touch and never overlap. */
export const LANE_PX = 56;

export interface Pt {
  /** Minutes since local midnight of the chart's day. */
  x: number;
  level: number;
}

/** The line's points as minutes of the day, in time order, only the ones inside 00:00-24:00. */
export function linePoints(points: readonly { at: string; level: number }[], date: string): Pt[] {
  return points
    .map((p) => ({ x: minutesOfDay(p.at, date), level: p.level }))
    .filter((p) => p.x >= 0 && p.x <= 1440 && p.level >= 0 && p.level <= 100)
    .sort((a, b) => a.x - b.x);
}

/**
 * The line as separate runs: a gap over {@link GAP_MINUTES} starts a new one, so a missing hour never reads as a decline (ADR 0034 D13).
 * For a `MIXED` curve the Garmin night part (the points before the first own sample, `curve.firstOwnAt`) is one connected stretch
 * whatever its spacing; the break rule applies from the first own sample on. `firstOwnX` is that instant as minutes of the day: null
 * means the line has no own point (all of it is the Garmin part); undefined means the server did not say (an older one), so nothing
 * over an hour is connected.
 */
export function lineRuns(pts: readonly Pt[], source: "GARMIN" | "MIXED" | null = "GARMIN", firstOwnX?: number | null): Pt[][] {
  let free = -1; // points up to this index are connected whatever the gap
  if (source === "MIXED" && firstOwnX !== undefined) {
    const own = firstOwnX === null ? -1 : pts.findIndex((p) => p.x >= firstOwnX);
    free = own < 0 ? pts.length - 1 : own;
  }
  const runs: Pt[][] = [];
  pts.forEach((p, i) => {
    const last = runs[runs.length - 1];
    if (last && (i <= free || p.x - last[last.length - 1].x <= GAP_MINUTES)) last.push(p);
    else runs.push([p]);
  });
  return runs;
}

/** SVG path data in the 100 x 100 plot (x = share of the day, y = 100 - level); a run of one point is a dot-length stroke. */
export function runPath(run: readonly Pt[]): string {
  const pts = run.length === 1 ? [run[0], { x: run[0].x + 1, level: run[0].level }] : run;
  return pts.map((p, i) => `${i ? "L" : "M"}${((p.x / 1440) * 100).toFixed(2)},${(100 - p.level).toFixed(2)}`).join(" ");
}

/**
 * The line's level at a minute of the day, or null in a data gap: interpolated inside a run, the nearest end within an hour
 * outside the line, null between two runs or further out (nobody measured a level there, so no marker claims one).
 */
export function levelAt(runs: readonly (readonly Pt[])[], minute: number): number | null {
  for (const r of runs) {
    if (minute < r[0].x || minute > r[r.length - 1].x) continue;
    for (let i = 1; i < r.length; i++) {
      if (minute <= r[i].x) return r[i - 1].level + ((r[i].level - r[i - 1].level) * (minute - r[i - 1].x)) / Math.max(1, r[i].x - r[i - 1].x);
    }
    return r[r.length - 1].level;
  }
  if (runs.length === 0) return null;
  const first = runs[0][0];
  const last = runs[runs.length - 1][runs[runs.length - 1].length - 1];
  if (minute < first.x && first.x - minute <= GAP_MINUTES) return first.level;
  if (minute > last.x && minute - last.x <= GAP_MINUTES) return last.level;
  return null;
}

/** A marker's circle (px); its centre sits this far from the plot's edge when it rests on the base line. */
export const MARKER_PX = 36;

export interface MarkerSpot {
  /** The moment of the marker; with `more` > 1 the first of the folded ones. */
  moment: EnergyMoment;
  /** More than 1: this one marker stands for that many moments ("+N"), and opens the list. */
  more: number;
  /** Share of the plot's width, 0-100. */
  left: number;
  /** Share of the plot's height, 0-100 (the line's level there). Unused with `gap`. */
  top: number;
  /** In a data gap: the marker rests on the base line, no stem. */
  gap: boolean;
  /** 0 = on the line, 1 = one {@link LANE_PX} away (up when it stays inside the plot, else down), with one stem to the line. */
  lane: 0 | 1;
  /** Vertical offset from the line in px: 0, -{@link LANE_PX} (up) or +{@link LANE_PX} (down). */
  dy: number;
}

/**
 * Where each moment's marker goes: on the line at its time (in a data gap: on the base line). A marker within {@link MARKER_CLEAR_PX}
 * of one in lane 0 goes to lane 1: up while it stays inside the plot box, else down. There are two lanes at most: more moments in
 * reach of the same lane-1 marker fold into it, and it shows their count instead of a picture.
 */
export function markerSpots(moments: readonly EnergyMoment[], runs: readonly (readonly Pt[])[], date: string, plotWidthPx: number, plotHeightPx: number): MarkerSpot[] {
  const sorted = [...moments].sort((a, b) => a.at.localeCompare(b.at));
  const items: MarkerSpot[] = [];
  const px: number[] = [];
  for (const moment of sorted) {
    const minute = Math.min(1440, Math.max(0, minutesOfDay(moment.at, date)));
    const x = (minute / 1440) * plotWidthPx;
    const level = levelAt(runs, minute);
    const gap = level === null;
    const near = (lane: 0 | 1) => items.findIndex((s, i) => s.lane === lane && Math.abs(px[i] - x) < MARKER_CLEAR_PX);
    if (near(0) < 0) {
      items.push({ moment, more: 1, left: (minute / 1440) * 100, top: gap ? 100 : 100 - level, gap, lane: 0, dy: 0 });
      px.push(x);
      continue;
    }
    const folded = near(1);
    if (folded >= 0) {
      items[folded] = { ...items[folded], more: items[folded].more + 1 };
      continue;
    }
    // the centre of the line's marker, from the plot's top; room above = its top edge stays inside the plot box
    const centre = gap ? plotHeightPx - MARKER_PX / 2 : ((100 - level) / 100) * plotHeightPx;
    const up = centre - LANE_PX - MARKER_PX / 2 >= 0;
    const down = centre + LANE_PX + MARKER_PX / 2 <= plotHeightPx;
    const goUp = up || (!down && centre >= plotHeightPx - centre);
    items.push({ moment, more: 1, left: (minute / 1440) * 100, top: gap ? 100 : 100 - level, gap, lane: 1, dy: goUp ? -LANE_PX : LANE_PX });
    px.push(x);
  }
  return items;
}

/** The chart's text alternative (design section 3.3): start, wake, lowest, now, limit, moments. */
export function chartAlt(w: Words, day: EnergyDay, yesterday: boolean, momentNames: string[]): string {
  const parts = [w[yesterday ? "energy.chart.alt.startYesterday" : "energy.chart.alt.start"]];
  if (day.wake) parts.push(fill(w["energy.chart.alt.wake"], { level: day.wake.level }));
  if (day.lowest) parts.push(fill(w["energy.chart.alt.lowest"], { level: day.lowest.level, time: hhmm(day.lowest.at) }));
  if (day.now && !yesterday) parts.push(fill(w["energy.chart.alt.now"], { level: day.now.level, time: hhmm(day.now.at) }));
  parts.push(fill(w["energy.chart.alt.limit"], { n: day.threshold }));
  if (momentNames.length > 0) parts.push(fill(w["energy.chart.alt.moments"], { list: momentNames.join(", ") }));
  return parts.join(" ");
}

// ---- insights (ADR 0034 section 10; design section 9) ----

/** The effect lines of a moment (design 9.2): `usual` and `extra` are separate lines; `extra` is the strong one. Every word is the caller's. */
export function effectLines(w: Words, fx: EnergyMomentEffect): { moment: string; extra: string | null } {
  const u = fx.usualDelta;
  if (u === null) return { moment: fill(w["energy.effect.moment.noUsual"], { before: fx.before, after: fx.after }), extra: null };
  const usual = fill(w[u < 0 ? "energy.effect.usual.lower" : u > 0 ? "energy.effect.usual.higher" : "energy.effect.usual.same"], { n: Math.abs(u) });
  const x = fx.extra;
  return {
    moment: fill(w["energy.effect.moment"], { before: fx.before, after: fx.after, usual }),
    // the level fell by -extra more than usual: a negative extra reads "zakte n meer"
    extra: x === null ? null : fill(w[x < 0 ? "energy.effect.extra.more" : x > 0 ? "energy.effect.extra.less" : "energy.effect.extra.same"], { n: Math.abs(x) }),
  };
}

/** The sentence of the mean extra drop around an item's moments ("Rond bezoek zakte je energie gemiddeld 7 meer ... (6 keer)"). */
export function momentEffectText(w: Words, item: string, extraMean: number, n: number): string {
  const key = extraMean < 0 ? "more" : extraMean > 0 ? "less" : "same";
  return fill(w[`energy.effect.item.${key}`], { item, n: Math.abs(extraMean), k: n });
}

type JournalLabels = Record<string, { name: string; inline: string }>;

/** The two forms of an item's name: `label` for a row ("Bezoek", the own name, "Dutje (Garmin)"), `inline` inside a sentence ("bezoek"). */
export function itemNames(w: Words, journal: JournalLabels, item: EnergyItem): { label: string; inline: string } {
  const code = item.code ?? "";
  if (item.kind === "OWN") return { label: item.name ?? "", inline: item.name ?? "" };
  if (item.kind === "CATEGORY") return { label: w[`energy.cat.${code}`] ?? code, inline: w[`energy.item.${code}`] ?? code };
  if (item.kind === "GARMIN") return { label: w[`energy.item.label.${code}`] ?? code, inline: w[`energy.item.${code}`] ?? code };
  const j = journal[code];
  return { label: j?.name ?? code, inline: j?.inline ?? code };
}

/** The icon of an item (D17): the fixed category's own, a picture for NAP/REST/SPORT; own, journal and stress items draw none, only the label. */
export function itemIcon(item: EnergyItem): EnergyCategory | EnergyIcon | null {
  if (item.kind === "CATEGORY") return (item.code as EnergyCategory) ?? null;
  if (item.kind === "GARMIN") return item.code === "GARMIN_NAP" ? "NAP" : item.code === "GARMIN_RELAX" ? "REST" : item.code === "WORKOUT" ? "SPORT" : null;
  return null;
}
