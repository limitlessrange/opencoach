"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState, useSyncExternalStore, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { Disclosure } from "@/components/ui/Disclosure";
import { PageHeader } from "@/components/ui/PageHeader";
import {
  deleteEnergyMoment,
  getEnergyCategories,
  postEnergyCategory,
  putEnergyBatteries,
  putEnergyMoment,
  type BatteriesWrite,
  type EnergyCategories,
  type EnergyDay,
  type EnergyCategory,
  type EnergyIcon as IconName,
  type EnergyMoment,
  type EnergyMomentSaved,
} from "@/lib/api";
import { localToday } from "@/lib/dates";
import { ageText, aroundTime, categoryName, checkIsDue, durationText, hhmm, newMomentId, nowMs, yesterdayOf, type Words } from "@/lib/energy";
import { DASH, formatDayHeading } from "@/lib/format";
import { fill } from "@/lib/planWords";
import { BatteryCard } from "./BatteryCard";
import { ConsentAgainSheet } from "./ConsentAgainSheet";
import { EnergyIcon } from "./EnergyIcons";
import { LogGridSheet, MomentSheet, OwnCategorySheet, type LogTarget } from "./EnergyLogSheets";
import { EnergyPlot, hasPlot } from "./EnergyPlot";
import { OutlookLine, OutlookSheet } from "./Insights";
import { useEnergyDay } from "./useEnergyDay";
import "./day.css";

/** A result line's undo verb stays this long, then goes; the line stays (design section 3.4). */
export const UNDO_MS = 10_000;
/** A tap that failed or is still on its way is the same write when tapped again within this time (same client id). */
const RETRY_MS = 60_000;
/** More moments than this and the list shows the first ones and "Nog {n}". */
const LIST_CAP = 8;

type Hook = ReturnType<typeof useEnergyDay>;
type Sheet = { k: "grid" } | { k: "own" } | { k: "outlook" } | { k: "moment"; moment: EnergyMoment | null; target: LogTarget | null } | { k: "consent" } | null;
type Result =
  | { kind: "logged"; id: string; text: string; undo: boolean; stamp: number }
  | { kind: "deleted"; moment: EnergyMoment; text: string; undo: boolean; stamp: number }
  | { kind: "undone" }
  | { kind: "failed" }
  | { kind: "error" };

const WIDE = "(min-width: 1100px)";
const subscribeWide = (cb: () => void) => {
  const mq = typeof window !== "undefined" ? window.matchMedia?.(WIDE) : undefined;
  mq?.addEventListener("change", cb);
  return () => mq?.removeEventListener("change", cb);
};
/** From 1100 px the screen has two columns; the DOM order has to equal the visual order in both layouts. */
const useWide = () => useSyncExternalStore(subscribeWide, () => window.matchMedia?.(WIDE).matches ?? false, () => false);

const cap = (s: string) => (s === "" ? s : s.charAt(0).toUpperCase() + s.slice(1));
const strip = ({ id, category, ownCategory, at, minutes }: EnergyMomentSaved): EnergyMoment => ({ id, category, ownCategory, at, minutes });
const bodyOf = (m: EnergyMoment) => ({ category: m.category, ownCategory: m.ownCategory, at: m.at, minutes: m.minutes });

/** `/energie` and `/energie?date=<yesterday>`: the day at a glance (ADR 0034 section 6, design section 3). Replaces the E8a placeholder. */
export function EnergyDayView({ date }: { date?: string }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const today = localToday();
  const yesterday = date !== undefined && date < today;
  const hook = useEnergyDay(date, !yesterday);
  return (
    <>
      <PageHeader title={yesterday ? e["energy.yesterday"] : e["energy.title"]} back={yesterday ? { href: "/energie", label: e["energy.backToday"] } : undefined} backClass="ed-back" actions={!yesterday} actionsClass="ed-actions" noPlus />
      {hook.day ? <DayBody day={hook.day} hook={hook} yesterday={yesterday} /> : hook.status === "error" ? <LoadError onRetry={hook.retry} /> : <Loading />}
    </>
  );
}

function Loading() {
  return (
    <main className="ui-main ed-main" aria-busy="true" data-state="loading">
      <div className="ed-col">
        <div className="ed-now">
          <div className="ed-skel" style={{ height: 40, maxWidth: "16rem" }} />
          <div className="ed-skel" style={{ height: 96, maxWidth: "20rem" }} />
          <div className="ed-skel" style={{ height: 64 }} />
        </div>
        <div className="ed-skel" style={{ height: 300 }} />
      </div>
      <div className="ed-col">
        <div className="ed-skel" style={{ height: 56, borderRadius: 999 }} />
        <div className="ed-skel" style={{ height: 380 }} />
      </div>
    </main>
  );
}

/** Nothing was ever shown and the read failed (also: the backend is not reachable): one sentence, "Opnieuw", and the door to the settings. */
function LoadError({ onRetry }: { onRetry: () => void }) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <main className="ui-main ed-narrow" data-state="error">
      <div className="ed-error-box">
        <p className="en-p" role="alert">
          {e["energy.error"]}
        </p>
        <button type="button" className="en-secondary" onClick={onRetry}>
          {e["energy.retry"]}
        </button>
      </div>
      <Doors />
    </main>
  );
}

function Doors({ patterns = false }: { patterns?: boolean }) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <nav className="ed-doors">
      {patterns && (
        <Link className="en-door" href="/energie/gegevens">
          <span>{e["energy.patterns.title"]}</span>
          <Chevron />
        </Link>
      )}
      <Link className="en-door" href="/settings/energie">
        <span>{e["energy.settingsDoor"]}</span>
        <Chevron />
      </Link>
    </nav>
  );
}

function DayBody({ day, hook, yesterday }: { day: EnergyDay; hook: Hook; yesterday: boolean }) {
  const { energy, common, batteries: bt } = useT();
  const e = energy.words as Words;
  const { write, rowWrite, putMoment, removeMoment, setBatteries, retry, reread } = hook;
  const wide = useWide();
  const [sheet, setSheet] = useState<Sheet>(null);
  const [result, setResult] = useState<Result | null>(null);
  const [cats, setCats] = useState<EnergyCategories | null>(null);
  const [showAll, setShowAll] = useState(false);
  // The card of the three parts moves up under the number from 16:00 until it is complete; decided once the day is readable (not while
  // the consent is missing, so a consent given at 17:00 counts at 17:00), never moved while the page is open (ADR 0035 section 2.6).
  const [up, setUp] = useState<boolean | null>(null);
  if (up === null && day.state !== "CONSENT_MISSING") setUp(!yesterday && checkIsDue(new Date(nowMs())) && day.batteries !== null && !day.batteries.complete);

  const askRef = useRef<HTMLButtonElement>(null);
  const listHead = useRef<HTMLHeadingElement>(null);
  const undoRef = useRef<HTMLButtonElement>(null);
  const refocus = useRef(false);
  const catsSeq = useRef(0);
  const attempt = useRef<{ key: string; id: string; at: string; t: number } | null>(null);
  const flight = useRef(new Map<string, Promise<unknown>>());
  const batterySeq = useRef(0);
  const batteryOpen = useRef(0); // battery writes on their way
  const batteryDropped = useRef(false); // a 200 body was dropped as out of date: one read once they have all settled (ADR 0035 7.9 B10)

  const loadCats = useCallback(() => {
    const mine = ++catsSeq.current;
    getEnergyCategories().then(
      (c) => {
        if (mine === catsSeq.current) setCats(c);
      },
      () => undefined,
    );
  }, []);
  const consentMissing = day.state === "CONSENT_MISSING";
  useEffect(() => {
    if (!consentMissing) loadCats();
  }, [consentMissing, loadCats]);

  // The undo verb goes after 10 s; the line stays. A focused verb hands the focus to "Wat deed je?" (never to the page top).
  const stamp = result && "undo" in result && result.undo ? result.stamp : null;
  useEffect(() => {
    if (stamp === null) return;
    const t = setTimeout(() => {
      if (document.activeElement === undoRef.current) refocus.current = true;
      setResult((r) => (r && "undo" in r && r.stamp === stamp ? { ...r, undo: false } : r));
    }, UNDO_MS);
    return () => clearTimeout(t);
  }, [stamp]);
  useEffect(() => {
    if (stamp === null && refocus.current) {
      refocus.current = false;
      askRef.current?.focus();
    }
  }, [stamp]);

  const ownList = [...day.ownCategories, ...(cats?.own ?? [])];
  const nameOf = (m: EnergyMoment) => categoryName(e, m, ownList);
  const iconOf = (m: EnergyMoment): EnergyCategory | IconName => m.category ?? ownList.find((c) => c.id === m.ownCategory)?.icon ?? "STAR";

  function openGrid() {
    loadCats();
    setSheet({ k: "grid" });
  }

  /** One tap: the moment is at now with a client id; marker and row appear at once; a retry of the same tap is the same row. */
  function logNow(target: LogTarget) {
    const key = target.category ?? `own:${target.ownCategory}`;
    const prev = attempt.current;
    const t = nowMs();
    const again = prev !== null && prev.key === key && t - prev.t < RETRY_MS;
    // a retry keeps the id (one row on the server) but is a new tap: its time is now
    const id = again ? prev.id : newMomentId();
    const at = new Date(t).toISOString();
    attempt.current = { key, id, at, t };
    const moment: EnergyMoment = { id, category: target.category, ownCategory: target.ownCategory, at, minutes: null };
    setSheet(null);
    putMoment(moment, target.own);
    const name = target.category ? e[`energy.cat.${target.category}`] : target.own.name;
    setResult({ kind: "logged", id, text: fill(e["energy.log.done"], { category: name, time: hhmm(at) }), undo: true, stamp: t });
    const mine = rowWrite(id);
    const p = write(() => putEnergyMoment(id, bodyOf(moment)));
    // every PUT of this id still on its way: an undo waits for all of them (a slower first PUT must not bring the row back)
    const chained = Promise.all([flight.current.get(id), p.catch(() => undefined)]);
    flight.current.set(id, chained);
    void chained.then(() => {
      if (flight.current.get(id) === chained) flight.current.delete(id);
    });
    p.then(
      (saved) => {
        if (attempt.current?.id === id) attempt.current = null;
        if (mine.current()) putMoment(strip(saved), undefined, saved.date);
      },
      () => {
        if (!mine.current()) return;
        removeMoment(id);
        setResult({ kind: "failed" });
      },
    );
  }

  /** A new moment of yesterday has no "now": the moment sheet asks for the time first. */
  const pick = (target: LogTarget) => (yesterday ? setSheet({ k: "moment", moment: null, target }) : logNow(target));

  async function undoLog(r: Extract<Result, { kind: "logged" }>) {
    const kept = day.moments.find((m) => m.id === r.id);
    if (attempt.current?.id === r.id) attempt.current = null;
    removeMoment(r.id);
    const mine = rowWrite(r.id);
    setResult({ kind: "undone" });
    await flight.current.get(r.id);
    try {
      await write(() => deleteEnergyMoment(r.id));
    } catch {
      if (!mine.current()) return;
      if (kept) putMoment(kept);
      setResult({ kind: "error" });
    }
  }

  async function deleteMoment(m: EnergyMoment) {
    setSheet(null);
    removeMoment(m.id);
    const mine = rowWrite(m.id);
    setResult({ kind: "deleted", moment: m, text: fill(e["energy.moment.deleted"], { category: nameOf(m) }), undo: true, stamp: nowMs() });
    try {
      await write(() => deleteEnergyMoment(m.id));
    } catch {
      if (!mine.current()) return;
      putMoment(m);
      setResult({ kind: "error" });
    }
  }

  async function undoDelete(m: EnergyMoment) {
    putMoment(m);
    setResult(null);
    const mine = rowWrite(m.id);
    try {
      const saved = await write(() => putEnergyMoment(m.id, bodyOf(m)));
      if (mine.current()) putMoment(strip(saved), undefined, saved.date);
    } catch {
      if (!mine.current()) return;
      removeMoment(m.id);
      setResult({ kind: "error" });
    }
  }

  async function saveMoment(m: EnergyMoment, at: string, minutes: number | null) {
    const mine = rowWrite(m.id);
    const saved = await write(() => putEnergyMoment(m.id, { category: m.category, ownCategory: m.ownCategory, at, minutes }));
    if (mine.current()) putMoment(strip(saved), undefined, saved.date);
    setSheet(null);
  }

  async function saveNewMoment(target: LogTarget, at: string, minutes: number | null) {
    const id = newMomentId();
    const mine = rowWrite(id);
    const saved = await write(() => putEnergyMoment(id, { category: target.category, ownCategory: target.ownCategory, at, minutes }));
    const m = strip(saved);
    if (mine.current()) putMoment(m, target.own, saved.date);
    const name = target.category ? e[`energy.cat.${target.category}`] : target.own.name;
    setSheet(null);
    setResult({ kind: "logged", id, text: fill(e["energy.log.done"], { category: name, time: hhmm(saved.at) }), undo: true, stamp: nowMs() });
  }

  async function createAndLog(name: string, icon: IconName) {
    const created = await write(() => postEnergyCategory(name, icon));
    setCats((c) => ({ fixed: c?.fixed ?? [], own: [...(c?.own ?? []).filter((x) => x.id !== created.id), created], ownMax: c?.ownMax ?? 5 }));
    pick({ category: null, ownCategory: created.id, own: created });
  }

  /** One tap of the check: only that statement (or the over-limit answer) goes. The 200 body is the date's new state; only the newest write's body applies. */
  async function saveBatteries(patch: BatteriesWrite) {
    const mine = ++batterySeq.current;
    batteryOpen.current++;
    try {
      const saved = await write(() => putEnergyBatteries(day.date, patch));
      if (mine === batterySeq.current) setBatteries(saved);
      else batteryDropped.current = true; // an older write's answer: the newer one failed or came first, so what the server holds is unknown
    } finally {
      batteryOpen.current--;
      // a failed newer write's own re-read is thrown away while an older write is still running (B10): read once, when all have settled
      if (batteryOpen.current === 0 && batteryDropped.current) {
        batteryDropped.current = false;
        reread();
      }
    }
  }

  // ---- blocks ----
  const dateLine = (
    <div className="ed-date">
      <span>{cap(formatDayHeading(day.date))}</span>
      {!yesterday && (
        <Link className="ed-link" href={`/energie?date=${yesterdayOf(day.date)}`}>
          <EnergyIcon name="chevL" className="ed-ico" />
          {e["energy.yesterday"]}
        </Link>
      )}
    </div>
  );

  if (consentMissing) {
    return (
      <main className="ui-main ed-narrow" data-state="consent-missing">
        <section className="ed-now">
          {dateLine}
          <p className="en-p">{e["energy.consentMissing"]}</p>
          <button type="button" className="en-primary" aria-haspopup="dialog" onClick={() => setSheet({ k: "consent" })}>
            {e["energy.consentMissing.read"]}
          </button>
          <p className="en-p2">{e["energy.consentMissing.kept"]}</p>
        </section>
        {sheet?.k === "consent" && (
          <ConsentAgainSheet
            onAgreed={() => {
              setSheet(null);
              retry();
            }}
            onClose={() => setSheet(null)}
          />
        )}
      </main>
    );
  }

  const stale = day.now?.stale === true;
  // the morning outlook (design 9.1): today only; Gisteren has no block 1
  // D17: while the usual band is still learning, that counter is the only one; the outlook's own LEARNING/WAITING line waits
  const usualLearning = day.usual != null && !day.usual.valid;
  const outlookQuiet = day.outlook != null && day.outlook.state !== "READY";
  const outlookLine = !yesterday && day.outlook && !(usualLearning && outlookQuiet) ? <OutlookLine outlook={day.outlook} onOpen={() => setSheet({ k: "outlook" })} /> : null;
  const usual = day.usual;
  const cmp = usual?.valid && usual.comparison ? fill(e[`energy.usual.${usual.comparison}`], { low: usual.low, high: usual.high }) : usual && !usual.valid ? fill(e["energy.usual.learning"], { n: usual.days }) : null;
  const numberBlock = yesterday ? (
    <section className="ed-now" aria-label={e["energy.yesterday"]}>
      {dateLine}
    </section>
  ) : day.state === "OK" && day.now ? (
    <section className="ed-now" aria-label={e["energy.now.label"]}>
      {dateLine}
      <div className="ed-read">
        <p className="ed-num">
          <b>{day.now.level}</b>
          <span>{e["energy.unit.of100"]}</span>
        </p>
        <p className={`ed-when${stale ? " ed-stale" : ""}`}>
          <span>{aroundTime(e, day.now.at)}</span>
          <span>{ageText(e, day.now.ageMinutes)}</span>
        </p>
      </div>
      <div className="ed-sentences">
        {stale ? (
          <p className="en-p en-rule">{e["energy.stale"]}</p>
        ) : (
          <>
            {day.now.level <= day.threshold && <p className="en-p ed-strong">{fill(e["energy.belowLimit"], { n: day.threshold })}</p>}
            {cmp && <p className="en-p">{cmp}</p>}
          </>
        )}
      </div>
      {outlookLine}
      <Disclosure tone="explain" className="ed-explain" summary={common.explain}>
        <p>{e["energy.explain.1"]}</p>
        <p>{e["energy.explain.2"]}</p>
        <p>{e["energy.explain.3"]}</p>
      </Disclosure>
    </section>
  ) : (
    <section className="ed-now" aria-label={e["energy.now.label"]}>
      {dateLine}
      <p className="en-p">{day.state === "NO_GARMIN" ? (bt.words as Words)["battery.noGarmin"] : e["energy.none"]}</p>
      {outlookLine}
      {day.state === "NO_GARMIN" && (
        <Link className="en-door" href="/settings/koppelingen#garmin">
          <span>{e["energy.noGarmin.connect"]}</span>
          <Chevron />
        </Link>
      )}
    </section>
  );

  const moments = day.moments;
  const shown = showAll ? moments : moments.slice(0, LIST_CAP);
  const plot = (day.state === "OK" || yesterday) && hasPlot(day);
  const panelTitle = e[yesterday ? "energy.chart.titleYesterday" : "energy.chart.title"];
  const listTitle = e[yesterday ? "energy.moments.titleYesterday" : "energy.moments.title"];
  const chartBlock = (
    <section className="ed-panel" aria-label={plot ? panelTitle : listTitle}>
      {plot && <EnergyPlot day={day} yesterday={yesterday} nameOf={nameOf} iconOf={iconOf} onOpen={(m) => setSheet({ k: "moment", moment: m, target: null })} onMore={() => listHead.current?.focus()} />}
      <div className={`ed-done${plot ? "" : " ed-first"}`}>
        <h2 ref={listHead} tabIndex={-1}>
          {listTitle}
        </h2>
        {moments.length === 0 ? (
          <p className="ed-none">{e["energy.moments.none"]}</p>
        ) : (
          shown.map((m) => (
            <button key={m.id} type="button" className="ed-mrow" aria-haspopup="dialog" onClick={() => setSheet({ k: "moment", moment: m, target: null })}>
              <span className="ed-ic">
                <EnergyIcon name={iconOf(m)} />
              </span>
              <span className="ed-nm" lang="nl">
                <b>{nameOf(m)}</b>
                {m.minutes !== null && <span>{durationText(e, m.minutes)}</span>}
              </span>
              <span className="ed-tm">{hhmm(m.at)}</span>
              <Chevron />
            </button>
          ))
        )}
        {!showAll && moments.length > LIST_CAP && (
          <button type="button" className="ed-morebtn" onClick={() => setShowAll(true)}>
            <span>{fill(e["energy.moments.more"], { n: moments.length - LIST_CAP })}</span>
            <Chevron />
          </button>
        )}
      </div>
    </section>
  );

  const resultLine = (r: Result | null): ReactNode => {
    if (!r) return null;
    if (r.kind === "undone") return e["energy.log.undone"];
    if (r.kind === "failed") return e["energy.log.failed"];
    if (r.kind === "error") return e["energy.saveFailed"];
    return (
      <>
        {r.text}
        {r.undo && (
          <button ref={undoRef} type="button" className="en-textbtn" onClick={() => void (r.kind === "logged" ? undoLog(r) : undoDelete(r.moment))}>
            {e["energy.log.undo"]}
          </button>
        )}
      </>
    );
  };
  const logBlock = (
    <div className="ed-log">
      <button ref={askRef} type="button" className="en-primary ed-ask" aria-haspopup="dialog" onClick={openGrid}>
        <EnergyIcon name="plus" />
        {e[yesterday ? "energy.log.askYesterday" : "energy.log.ask"]}
      </button>
      <p className="ed-result" role="status">
        {resultLine(result)}
      </p>
    </div>
  );

  const checkBlock = <BatteryCard key={day.date} batteries={day.batteries} check={day.check} yesterday={yesterday} onSave={saveBatteries} />;
  const rowsBlock = day.state !== "NO_GARMIN" && hasRows(day) ? <Rows day={day} yesterday={yesterday} /> : null;

  const checkUp = up === true;
  return (
    <main className="ui-main ed-main" data-state={day.state}>
      <div className="ed-col">
        {numberBlock}
        {checkUp && !wide && checkBlock}
        {chartBlock}
      </div>
      <div className="ed-col">
        {checkUp && wide && checkBlock}
        {logBlock}
        {!checkUp && checkBlock}
        {rowsBlock}
        <Doors patterns />
      </div>
      {sheet?.k === "grid" && <LogGridSheet cats={cats} yesterday={yesterday} onPick={pick} onAdd={() => setSheet({ k: "own" })} onClose={() => setSheet(null)} />}
      {sheet?.k === "outlook" && day.outlook && <OutlookSheet outlook={day.outlook} onClose={() => setSheet(null)} />}
      {sheet?.k === "own" && <OwnCategorySheet onSave={createAndLog} onCancel={() => setSheet({ k: "grid" })} />}
      {sheet?.k === "moment" && (
        <MomentSheet
          key={sheet.moment?.id ?? "new"}
          title={sheet.moment ? nameOf(sheet.moment) : sheet.target ? (sheet.target.category ? e[`energy.cat.${sheet.target.category}`] : sheet.target.own.name) : ""}
          moment={sheet.moment}
          effect={sheet.moment?.effect}
          date={day.date}
          onSave={(at, minutes) => (sheet.moment ? saveMoment(sheet.moment, at, minutes) : sheet.target ? saveNewMoment(sheet.target, at, minutes) : Promise.resolve())}
          onDelete={sheet.moment ? () => void deleteMoment(sheet.moment as EnergyMoment) : null}
          onCancel={() => setSheet(null)}
        />
      )}
    </main>
  );
}

const hasRows = (day: EnergyDay) => day.wake !== null || day.lowest !== null || (day.rows !== null && Object.values(day.rows).some((v) => v !== null));

/** Cijfers van vandaag (design section 3.6): ruled rows; a null value is the dash and no word; medication greys the two heart rows and adds the note. */
function Rows({ day, yesterday }: { day: EnergyDay; yesterday: boolean }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const rows = day.rows;
  const grey = (k: string) => day.greyed.includes(k);
  const word = (c: string | null) => (c ? e[`energy.cmp.${c}`] : null);
  // one duration format on this screen: "6 uur 52 min", as the moments' durations
  const sleep = rows?.sleepMinutes != null ? durationText(e, rows.sleepMinutes) : null;
  type Row = { key: string; label: string; value: ReactNode; unit?: string; word: string | null; greyed?: boolean };
  const list: Row[] = [
    { key: "wake", label: e["energy.row.wake"], value: day.wake?.level ?? null, word: word(day.wake?.comparison ?? null) },
    { key: "lowest", label: e[yesterday ? "energy.row.lowestYesterday" : "energy.row.lowest"], value: day.lowest?.level ?? null, word: day.lowest ? aroundTime(e, day.lowest.at) : null },
    { key: "sleep", label: e["energy.row.sleep"], value: sleep, word: word(rows?.sleep ?? null) },
    { key: "stress", label: e["energy.row.stress"], value: rows?.stressAvg ?? null, unit: e["energy.unit.of100"], word: word(rows?.stress ?? null) },
    { key: "restingHr", label: e["energy.row.restingHr"], value: rows?.restingHr ?? null, unit: e["energy.unit.perMin"], word: word(rows?.restingHrCmp ?? null), greyed: grey("RESTING_HR") },
    { key: "hrv", label: e["energy.row.hrv"], value: rows?.hrv ?? null, unit: e["energy.unit.ms"], word: word(rows?.hrvCmp ?? null), greyed: grey("HRV") },
  ];
  // before the first data (NO_DATA_YET) only the rows that have a value: a column of dashes says nothing
  const shown = day.state === "NO_DATA_YET" ? list.filter((r) => r.value !== null) : list;
  return (
    <section className="ed-sec" aria-labelledby="ed-rows-h">
      <h2 id="ed-rows-h" className="ed-h2">
        {e[yesterday ? "energy.rows.titleYesterday" : "energy.rows.title"]}
      </h2>
      <dl className="ed-rows">
        {shown.map((r) => (
          <div key={r.key} className={`ed-row${r.greyed ? " ed-greyed" : ""}`} data-row={r.key}>
            <dt>{r.label}</dt>
            <dd>
              {r.value === null ? DASH : r.value}
              {r.value !== null && r.unit && (
                <>
                  {" "}
                  <small>{r.unit}</small>
                </>
              )}
            </dd>
            {r.value !== null && !r.greyed && r.word && <p className="ed-w">{r.word}</p>}
          </div>
        ))}
      </dl>
      {day.greyed.length > 0 && <p className="ed-note">{e["energy.med.note"]}</p>}
    </section>
  );
}
