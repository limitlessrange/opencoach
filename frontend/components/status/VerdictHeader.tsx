"use client";

import Link from "next/link";
import { useContext, useEffect, useState } from "react";
import { PreviewSyncContext } from "@/components/onboarding/WeekStrip";
import { useT } from "@/components/i18n/LangProvider";
import { MetricMark } from "@/components/v2/Marks";
import type { Home, Status } from "@/lib/api";
import { useRefresh } from "./useRefresh";
import { formatNumber } from "@/lib/format";
import {
  becauseHref,
  becauseSpoken,
  firstNight,
  fitRows,
  nothingFetched,
  plain,
  readinessScore,
  sentence1,
  sentence2,
  spokenVerdict,
  stair,
  verdictNote,
  type FitRow,
} from "@/lib/status";
import { useNog } from "@/components/nogarmin/useNog";
import { checkinVerdict, isCheckin } from "@/lib/checkinVerdict";
import { cardBecause, heroReason } from "@/lib/todayLine";
import { dayState } from "@/lib/dayColour";
import { Chevron } from "@/components/ui/Chevron";
import { WeightMini } from "@/components/week/WeightRow";
import { RichText, StairGlyph } from "./Glyphs";
import { TileValue, sharedScale, tileSegments } from "./TileValue";
import "@/components/nogarmin/nogarmin.css";

/**
 * V5-2 (the app's tile): the chart on a tile's bottom edge, decorative (the tile's own words say it). Eten = a 6 px bar, the
 * Eten hue = eaten on a `surface` track with a 1.5 px ink tick at the target; Gewicht = the weight sparkline (line in the weight
 * hue, the end dot, the goal rule), as on the Week foot.
 */
function TileChart({ chart }: { chart: NonNullable<FitRow["chart"]> }) {
  if (chart.kind === "weight") return <WeightMini weight={chart.weight} />;
  return (
    <span className="v5-meter" data-testid="tile-meter" aria-hidden="true">
      <i style={{ width: `${(chart.fill * 100).toFixed(2)}%` }} />
      <b style={{ left: `calc(${(chart.tick * 100).toFixed(2)}% - 0.75px)` }} />
    </span>
  );
}

/** Past / Liever niet as a `dl` (wide: right of the verdict behind an ink rule; phone: under the answers). */
export function Fits({ rows, className, tile = false }: { rows: FitRow[]; className: string; tile?: boolean }) {
  // S10: the tiles of a row show one numeral size, the smallest step-down any of them needs
  const [fits, setFits] = useState<Record<string, number>>({});
  const shared = sharedScale(Object.values(fits));
  const report = (term: string) => (scale: number) => setFits((p) => (p[term] === scale ? p : { ...p, [term]: scale }));
  if (rows.length === 0) return null;
  const value = (r: FitRow) => {
    if (r.pending === "loading") return <span className="ui-skel v3-fit-skel" aria-hidden="true" />;
    if (r.pending)
      return (
        <span className="v3-fit-none">
          <span aria-hidden="true">—</span>
          <span className="ui-sr">{r.pending.unavailable}</span>
        </span>
      );
    // V5-2 §5/§7: a tile's value is its numeral line (`stat`, one line) over ink2 secondary lines
    const seg = tile ? tileSegments(r.rich) : null;
    return seg ? <TileValue seg={seg} joined={plain(r.rich)} shared={shared} onFit={report(r.term)} /> : <RichText rich={r.rich} />;
  };
  return (
    <dl className={`v3-fits ${className}`}>
      {rows.map((r) => (
        <div key={r.term} className={`v3-fit${r.domain ? ` m-${r.domain}` : ""}`} data-domain={r.domain}>
          <dt>
            {r.domain && <i className={`mk ${r.domain === "food" ? "hx" : "dn"}`} aria-hidden="true" />}
            {r.term}
          </dt>
          <dd>
            {r.href ? (
              // D76: the spoken form (parts joined with ", ") is the link's name; the dots of the visible text are not read
              <Link className="v3-fit-link" href={r.href} aria-label={r.spoken}>
                <span className="v5-tile-body">
                  <span>{value(r)}</span>
                  {tile && r.chart && <TileChart chart={r.chart} />}
                </span>
                <Chevron />
              </Link>
            ) : (
              value(r)
            )}
            {r.caption && <small className="v3-fit-cap">{r.caption}</small>}
          </dd>
        </div>
      ))}
    </dl>
  );
}

/**
 * "Nu ophalen": the existing POST /api/sync, a spinner while its run is followed on the status (ADR 0048 R29), then the page
 * re-reads once. It follows the same outcome as the readout: a failure is said beside the button, also when it was remembered
 * from another page (R30); a run that went well says nothing here (the verdict changes).
 */
function FetchNow({ lastSyncedAt, onSynced }: { lastSyncedAt: string | null; onSynced: () => Promise<boolean> }) {
  const { status: t } = useT();
  const { busy, outcome, started, reason, failed, start } = useRefresh(lastSyncedAt, onSynced);
  const note = busy
    ? started === "ALREADY_RUNNING"
      ? t.fetch.running
      : started
        ? t.fetch.started
        : null
    : outcome === "FAILED"
      ? (reason ?? t.fetch.failed)
      : outcome === null && failed
        ? t.fetch.failed
        : null;

  return (
    <div className="v3-fetch">
      <button type="button" className="v3-btn" onClick={() => void start()} disabled={busy} aria-busy={busy || undefined}>
        {busy && <span className="v3-spin" aria-hidden="true" />}
        {busy ? t.fetch.busy : t.fetch.now}
      </button>
      {/* R36: before the first fetch there is no night "not in Garmin Connect yet" to look for */}
      {lastSyncedAt !== null && <span>{t.fetch.hint}</span>}
      {/* always there: a screen reader only hears a line that fills, not one that arrives filled */}
      <span role="status" className="v3-fetch-note">
        {note}
      </span>
    </div>
  );
}

/** §7 LearningRows: per domain, mark + name, progress bar, "werkt al" / "5 van 14 dagen" / "5 van 28 dagen". */
function LearningRows({ s }: { s: Status }) {
  const { status: t } = useT();
  const rows = [
    { key: "sleep", metric: "sleep" as const, name: t.domain.SLEEP_STRESS.split(" ")[0], a: s.sleepStress.availability },
    { key: "rec", metric: "hrv" as const, name: t.domain.RECOVERY, a: s.recovery.availability },
    { key: "perf", metric: "load" as const, name: t.domain.PERFORMING, a: s.performing.availability },
  ];
  return (
    <ul className="v3-learn" aria-label={t.learnRows.label}>
      {rows.map(({ key, metric, name, a }) => {
        const learning = a.status === "LEARNING" && a.have != null && a.need != null && a.need > 0;
        const first = firstNight(s, a); // R36: nothing was ever fetched
        const notIn = first || a.status === "NOT_IN_YET"; // O5 V3: nothing is in yet, so no full bar and no "works already"
        const pct = learning ? Math.min(100, Math.round(((a.have ?? 0) / (a.need ?? 1)) * 100)) : notIn ? 0 : 100;
        const count = first ? t.firstNight : notIn ? t.notInYet :!learning ? t.learnRows.sleepWorks :a.unit === "DAYS" ? t.learnRows.days(a.have ?? 0, a.need ?? 0) : t.learnRows.nights(a.have ?? 0, a.need ?? 0);
        return (
          <li key={key}>
            <span className="v3-learn-lab">
              <MetricMark metric={metric} />
              {name}
            </span>
            <span className="v3-bar" aria-hidden="true">
              <i style={{ width: `${pct}%` }} />
            </span>
            <span className="v3-learn-cnt num">{count}</span>
          </li>
        );
      })}
    </ul>
  );
}

/**
 * v5 §4 the hero: a panel filled with the day colour (`data-day` = the stair step the call shows, lib/dayColour.ts; absent =
 * a neutral `surface` panel while the advice is pending / unknown), the only place that colour appears.
 * v4 §3/§5 VerdictHeader: eyebrow = StairGlyph + call word and "Gereedheid N ›" at its right
 * end (D8); h1 = headline (760, wdth 86) + deck (440, the SAME ink, D15); the pending fetch. The because line, the notes, the
 * learning rows and Past / Liever niet moved into the why card (V5-2 §13.1). One spoken sentence via aria-describedby (§11).
 */
const SEEN_KEY = "gc-verdict-day";

/** v4 D17: the entrance (rise 6 + fade 320 ms, deck +60 ms) plays once per NEW verdict day; CSS drops it under reduced motion. */
function useFirstOpen(date: string, silent: boolean): boolean {
  const [first] = useState(() => {
    if (silent) return false; // O5 V9: the flow's preview neither plays nor consumes the person's entrance
    try {
      return typeof window !== "undefined" && window.localStorage.getItem(SEEN_KEY) !== date;
    } catch {
      return false;
    }
  });
  useEffect(() => {
    if (silent) return;
    try {
      window.localStorage.setItem(SEEN_KEY, date);
    } catch {
      // private mode: no entrance bookkeeping
    }
  }, [date, silent]);
  return first;
}

/** What both the hero and the why card read: the same call, computed once per component from the same inputs. */
function useCall(s: Status, home: Home | null, hasPlan: boolean, firstSync: boolean, heavier: boolean) {
  const { status: t, onboarding } = useT();
  const { n } = useNog();
  // ADR 0033 section 4: during the first sync the headline is `today.first` / `today.firstDeck`, not the pending words
  const first = firstSync ? { s1: onboarding.words["today.first"], s2: onboarding.words[nothingFetched(s) ? "today.waitDeck" : "today.firstDeck"] } : null;
  // ADR 0033 section 5.2 / D92: a call decided from the check-in alone has its own sentences and no Garmin parts
  const cv = isCheckin(s) ? checkinVerdict(t, n, s, home, hasPlan, heavier) : null;
  // ADR 0014 S31: the one reason line of the hero; neither the first-sync headline nor a CHECKIN call has one (S31.1). Where it
  // stands the why card has no "Vooral door" (one place per page, S31.5).
  const hero = first || cv ? null : heroReason(t, s);
  return { t, first, cv, hero };
}

/**
 * V5-2 §13.1 row 7, the why card: "Vooral door …" (the whole line one link), the honest line, the verdict note, the learning
 * rows, then a hairline and Past / Liever niet (or Al bekend / Slaap / Morgen). One job per card; a pending call with nothing
 * to say draws no card.
 */
export function WhyCard({ s, home, hasPlan = true, heavier = false, firstSync = false }: { s: Status; home: Home | null; hasPlan?: boolean; heavier?: boolean; firstSync?: boolean }) {
  const { t, first, cv, hero } = useCall(s, home, hasPlan, firstSync, heavier);
  const because = first ? [] : cv ? cv.because : cardBecause(t, s, hero).rich;
  // E36 (O3 fix B4): under CHECKIN only the notes that need no Garmin data stay: on REST the rest note, at any phase
  const note = cv ? (s.verdict.call.level === "REST" ? <p className="v3-note">{t.notes.rest}</p> : null) : noteOf(t, s);
  const learning = !cv && (s.learning.active || s.verdict.lead.domain === "LEARNING");
  const fits = fitRows(t, s);
  if (because.length === 0 && !cv?.honest && !note && !learning && fits.length === 0) return null;
  return (
    <div className="v5-card v5-why">
      <BecauseLine s={s} home={home} hasPlan={hasPlan} heavier={heavier} firstSync={firstSync} />
      {cv?.honest && <p className="v3-honest">{cv.honest}</p>}
      {note}
      {learning && <LearningRows s={s} />}
      <Fits rows={fits} className="v5-why-fits" />
    </div>
  );
}

/** The verdict shows "Nu ophalen", the page's one black button then (ADR 0051 look M6: another commit on the page is the lighter one). */
export const fetchNowStands = (s: Status, firstSync: boolean, stripOn: boolean): boolean => !isCheckin(s) && s.night.status === "PENDING" && !firstSync && !stripOn;

export function VerdictHeader({
  s,
  home,
  onSynced,
  hasPlan = true,
  heavier = false,
  firstSync = false,
  stripOn = false,
}: {
  s: Status;
  home: Home | null;
  onSynced: () => Promise<boolean>;
  /** R22 (#54): the strip is on the page and holds the one fetch button: "Nu ophalen" is not drawn. */
  stripOn?: boolean;
  /** S30: today has a planned session and none of the items is heavier than the call. */
  hasPlan?: boolean;
  /** S30: an item that is not SKIPPED is heavier than the call. */
  heavier?: boolean;
  firstSync?: boolean;
}) {
  const enter = useFirstOpen(s.date, useContext(PreviewSyncContext) !== null);
  const { t, first, cv, hero } = useCall(s, home, hasPlan, firstSync, heavier);
  const st = cv ?? stair(t, s);
  const s1 = first ? first.s1 : cv ? cv.s1 : sentence1(t, s, home);
  const s2 = first ? first.s2 : cv ? cv.s2 : sentence2(t, s, hasPlan);
  const score = cv ? null : readinessScore(s);
  const pending = !cv && s.night.status === "PENDING";
  return (
    <section className="v3-verdict" aria-labelledby="v3-verdict-h" data-day={dayState(st.step) ?? undefined} data-enter={enter || undefined} data-basis={cv ? "CHECKIN" : undefined} data-asking={cv?.asking || undefined}>
      <p className="ui-sr" id="v3-spoken">
        {first ? `${first.s1} ${first.s2}` : cv ? cv.sentence : spokenVerdict(t, s, home, hasPlan)}
      </p>
      <div className="v3-eyebrow">
        <span className={`v3-day${st.step === 0 ? " v3-wait" : ""}`}>
          <StairGlyph step={st.step} label={st.spoken} size={52 / 34} />
          <span aria-hidden="true">{st.word}</span>
        </span>
        {score !== null ? (
          <Link className="v3-score" href="/cijfers">
            {t.readiness} <b className="num">{formatNumber(score)}</b>
            <span aria-hidden="true"> ›</span>
          </Link>
        ) : pending ? (
          <span className="v3-score">
            {t.readiness} <b>{t.readinessFollows}</b>
          </span>
        ) : null}
      </div>
      <h1 id="v3-verdict-h" aria-describedby="v3-spoken">
        {s1 && <span className="v4-s1">{s1} </span>}
        <span className="v3-act">{s2}</span>
      </h1>
      {hero &&
        (hero.href ? (
          // S31.4: the whole line is ONE link (the spoken label = the line + "Opent {page}."); " ›" is the visible door
          <Link className="v5-reason" href={hero.href} aria-label={hero.spoken}>
            <span>
              <RichText rich={hero.rich} />
              <span aria-hidden="true">{t.reason.go}</span>
            </span>
          </Link>
        ) : (
          <p className="v5-reason">
            <span>
              <RichText rich={hero.rich} />
            </span>
          </p>
        ))}
      {fetchNowStands(s, firstSync, stripOn) && <FetchNow lastSyncedAt={s.lastSyncedAt} onSynced={onSynced} />}
    </section>
  );
}

/** The "Vooral door …" line: the first line of the why card. */
function BecauseLine({ s, home, hasPlan, heavier, firstSync }: { s: Status; home: Home | null; hasPlan: boolean; heavier: boolean; firstSync: boolean }) {
  const { t, first, cv, hero } = useCall(s, home, hasPlan, firstSync, heavier);
  const because = first ? [] : cv ? cv.because : cardBecause(t, s, hero).rich;
  const href = because.length > 0 ? (cv ? cv.becauseHref : becauseHref(s)) : null;
  return (
    <>
      {because.length > 0 && (
        <p className="v3-because">
          {href ? (
            // S9a: the whole line is ONE link; the spoken label is the plain line + "Opent {page}."; " ›" is the visible door
            <Link className="v3-because-link" href={href} aria-label={cv ? cv.becauseSpoken : becauseSpoken(t, s)}>
              <RichText rich={because} />
              <span className="v3-because-go" aria-hidden="true">{" ›"}</span>
            </Link>
          ) : (
            <RichText rich={because} />
          )}
        </p>
      )}
    </>
  );
}

function noteOf(t: ReturnType<typeof useT>["status"], s: Status) {
  const n = verdictNote(t, s);
  if (!n) return null;
  return (
    <p className="v3-note">
      {n.lead && <b>{n.lead}</b>}
      {n.text}
    </p>
  );
}
