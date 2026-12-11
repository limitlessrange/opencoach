"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useId, useRef, useState } from "react";
import { ApiError, INVALID_JOURNAL_ENTRY, NO_JOURNAL_ENTRY, deleteJournalEntry, getInsights, putJournalEntry } from "@/lib/api";
import type { Journal, JournalDayKey, JournalEntry, JournalGroup, JournalInsights, JournalItem } from "@/lib/api";
import { partLabel } from "@/lib/bodyParts";
import { JOURNAL_GROUPS, dayLabel, dayOf, entryFor, itemInfo, itemName, itemsOf } from "@/lib/journal";
import { UNREACHABLE, plainError } from "@/lib/errors";
import { PARTS } from "@/components/body/body-parts";
import { BodyMap } from "@/components/body/BodyMap";
import { PageError, PageLoading } from "@/components/home/PageState";
import { useHome } from "@/components/home/useHome";
import { useT } from "@/components/i18n/LangProvider";
import { T } from "@/lib/i18n";
import { Segmented } from "@/components/ui/Segmented";
import { Section } from "@/components/ui/Section";
import { Chevron } from "@/components/ui/Chevron";
import { ScopeSwitch } from "@/components/v2/ScopeSwitch";
import { FrequencyStrip } from "@/components/v2/FrequencyStrip";
import { JournalPrompts } from "./JournalPrompts";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import "./journal.css";

const PART_ORDER = new Map(PARTS.map((p, i) => [p.id, i]));

interface Draft {
  time?: string | null;
  parts?: string[];
}

/**
 * One plain sentence for a failed write; 400 says so plainly (a time or part the backend refused). A chip tap is NOT kept (the
 * chip stays as it was: tap again); a time or parts edit is (the draft stays on screen).
 */
function failure(e: unknown, what: string, edit: boolean): string {
  const f = T().journal.failure;
  const outcome = edit ? f.editKept : f.tapNotSaved;
  const base = plainError(e, "");
  if (base === UNREACHABLE) return `${UNREACHABLE} ${edit ? f.unreachableEdit(what) : outcome}`;
  if (e instanceof ApiError && e.status === 400) return f.notAccepted(what, e.code === INVALID_JOURNAL_ENTRY, outcome);
  return f.couldNotSave(what, edit, outcome);
}

/** Optional "where" of a body-part item: a button that reveals the body map in selection mode. */
function Where({ item, parts, onChange }: { item: JournalItem; parts: string[]; onChange: (parts: string[]) => void }) {
  const { journal: tj } = useT();
  const uid = useId();
  const [open, setOpen] = useState(false);
  const toggle = (id: string) => onChange((parts.includes(id) ? parts.filter((p) => p !== id) : [...parts, id]).sort((a, b) => (PART_ORDER.get(a) ?? 0) - (PART_ORDER.get(b) ?? 0)));
  return (
    <div className="jr-where">
      <button type="button" className="jr-where-btn" aria-expanded={open} aria-controls={open ? `${uid}-map` : undefined} onClick={() => setOpen(!open)}>
        <span>{tj.where.button}</span>
        <span className="ui-sub">{parts.length === 0 ? tj.where.wholeBody : parts.map(partLabel).join(", ")}</span>
      </button>
      {open && (
        <div id={`${uid}-map`}>
          <BodyMap entries={[]} pick={{ selected: parts, onToggle: toggle }} labels={false} heading={tj.where.heading(itemInfo(item).inline)} headingLevel={3} className="jr-map" />
        </div>
      )}
    </div>
  );
}

/**
 * The journal sheet (ADR 0010 section 8), a sub-route of Today: Today/Yesterday, the three groups as toggle chips. A tap writes
 * at once, a second tap removes; a logged body-part item gets an optional time and "Where?". No Save button: the status line
 * (polite live region) says what was written, and a failed write keeps the choice and says so.
 */
export function JournalView() {
  const { journal: tj, v2 } = useT();
  const uid = useId();
  const days = (["today", "yesterday"] as JournalDayKey[]).map((d) => ({ value: d, label: dayLabel(d) }));
  const params = useSearchParams();
  const start = params.get("day") === "yesterday" ? "yesterday" : "today";
  // ADR 0028 item 10: "Klaar" only for someone who arrived from the check-in (?from=check-in); a Verloop segment has none.
  const fromCheckIn = params.get("from") === "check-in";
  const { state, reread, patch, retry } = useHome();
  const [day, setDay] = useState<JournalDayKey>(start);
  const [status, setStatus] = useState("");
  const [problem, setProblem] = useState("");
  const [drafts, setDrafts] = useState<Record<string, Draft>>({});
  const chain = useRef<Promise<void>>(Promise.resolve());
  const pending = useRef<Record<string, number>>({});
  const [saving, setSaving] = useState<string[]>([]);
  const todayDate = state.kind === "ready" ? state.home.journal.today.date : null;
  const seenDate = useRef<string | null>(null);
  const [insights, setInsights] = useState<{ kind: "loading" } | { kind: "error" } | { kind: "ready"; journal: JournalInsights }>({ kind: "loading" });

  // Hoe vaak (5 weeks) comes from the journal findings (ADR 0010 section 7): their WITH days. Its failure stays local.
  useEffect(() => {
    let live = true;
    getInsights().then(
      (r) => live && setInsights(Array.isArray(r?.journal?.cards) ? { kind: "ready", journal: r.journal } : { kind: "error" }),
      () => live && setInsights({ kind: "error" }),
    );
    return () => {
      live = false;
    };
  }, []);

  // A tab left open past midnight: the next read (a write's answer or the quiet re-read below) brings a new "today".
  useEffect(() => {
    if (todayDate === null) return;
    if (seenDate.current !== null && seenDate.current !== todayDate) setStatus(tj.newDay);
    seenDate.current = todayDate;
  }, [todayDate, tj.newDay]);

  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === "visible") void reread();
    };
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [reread]);

  const bar = <VerloopSegments current="journal" title={tj.pageTitle} />;
  if (state.kind === "loading") return <PageLoading title={tj.pageTitle} header={bar} text={tj.loading} />;
  if (state.kind === "error") return <PageError title={tj.pageTitle} header={bar} error={state.error} onRetry={retry} fallback={tj.loadError} />;
  const journal = state.home.journal;

  /** Writes run one after the other, so a quick time change after a tap can never overtake it. */
  function write(key: string, what: string, run: () => Promise<Journal>, done: string, edit: boolean) {
    pending.current[key] = (pending.current[key] ?? 0) + 1;
    setSaving((s) => [...s, key]);
    const before = journal.today.date;
    chain.current = chain.current.then(async () => {
      let ok = false;
      try {
        const next = await run();
        ok = true;
        patch({ journal: next });
        const newDay = next.today.date !== before;
        if (newDay) void reread();
        setProblem("");
        setStatus(newDay ? tj.newDay : done);
      } catch (e) {
        if (e instanceof ApiError && e.status === 404 && e.code === NO_JOURNAL_ENTRY) {
          setProblem("");
          setStatus(tj.alreadyRemoved(what));
          void reread();
        } else {
          setStatus("");
          setProblem(failure(e, what, edit));
        }
      }
      pending.current[key] -= 1;
      setSaving((s) => {
        const at = s.indexOf(key);
        return at < 0 ? s : [...s.slice(0, at), ...s.slice(at + 1)];
      });
      if (pending.current[key] === 0 && ok) setDrafts((d) => Object.fromEntries(Object.entries(d).filter(([k]) => k !== key)));
      if (ok) void reread();
    });
  }

  function tap(item: JournalItem) {
    const key = `${day}:${item}`;
    if ((pending.current[key] ?? 0) > 0) return;
    const name = itemName(item);
    const when = day === "today" ? tj.whenToday : tj.whenYesterday;
    if (entryFor(dayOf(journal, day), item)) {
      setDrafts((d) => Object.fromEntries(Object.entries(d).filter(([k]) => k !== key)));
      write(key, name, () => deleteJournalEntry(day, item), tj.removed(name, when), false);
    } else {
      write(key, name, () => putJournalEntry(day, item), tj.logged(name, when), false);
    }
  }

  function change(entry: JournalEntry, over: Draft) {
    const key = `${day}:${entry.item}`;
    const draft = { ...drafts[key], ...over };
    setDrafts((d) => ({ ...d, [key]: draft }));
    const time = draft.time !== undefined ? draft.time : entry.time;
    const parts = draft.parts ?? entry.parts;
    const name = itemName(entry.item);
    write(key, name, () => putJournalEntry(day, entry.item, { time, parts }), tj.updated(name), true);
  }

  const today = dayOf(journal, day);

  // v2 §7 JournalRow: a 52 px toggle row per item (check circle, name, "gelogd 08:10"), saved on tap.
  const group = (g: { id: JournalGroup; name: string }) => (
    <Section key={g.id} title={g.name} flush className="jr-group">
      <ul className="jr-rows">
        {itemsOf(g.id).map((info) => {
          const entry = entryFor(today, info.id);
          return (
            <li key={info.id}>
              <button type="button" className="jr-chip jr-row" aria-pressed={entry !== undefined} aria-disabled={saving.includes(`${day}:${info.id}`) || undefined} onClick={() => tap(info.id)}>
                <span className="ui-check" data-on={entry ? "" : undefined} aria-hidden="true">
                  {entry && (
                    <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round">
                      <path d="M3.5 8.5l3 3 6-7" />
                    </svg>
                  )}
                </span>
                <span className="jr-row-name">
                  {info.name}
                  {entry && (
                    <span className="jr-row-s" aria-hidden="true">
                      {entry.time ? v2.loggedAt(entry.time) : v2.logged}
                      {entry.parts.length > 0 && ` · ${entry.parts.map(partLabel).join(", ").toLowerCase()}`}
                    </span>
                  )}
                </span>
              </button>
            </li>
          );
        })}
      </ul>
      {itemsOf(g.id)
        .filter((info) => info.bodyParts)
        .map((info) => {
          const entry = entryFor(today, info.id);
          if (!entry) return null;
          const draft = drafts[`${day}:${info.id}`];
          const time = draft?.time !== undefined ? draft.time : entry.time;
          const parts = draft?.parts ?? entry.parts;
          return (
            <div key={info.id} className="jr-detail" role="group" aria-label={tj.detailsLabel(info.name)}>
              <p className="jr-detail-title">{info.name}</p>
              <label className="jr-time">
                <span className="ui-sub">{tj.timeOptional}</span>
                <input type="time" value={time ?? ""} onChange={(e) => change(entry, { time: e.target.value === "" ? null : e.target.value })} />
              </label>
              <Where item={info.id} parts={parts} onChange={(next) => change(entry, { parts: next })} />
            </div>
          );
        })}
    </Section>
  );

  const openSpots = state.home.body.open.length;
  const onMoment = (next: Journal | null) => {
    if (next) patch({ journal: next });
    return reread();
  };

  // v2 §3 Dagboek inside Verloop (ADR 0024 §4.4): the one segmented control (Verloop's) with Dagboek | Lichaam as chips
  // under it, then the day as a text switch (the list's heading, not a third bar) → open moment → 3 groups → Hoe vaak
  // (5 weeks) → Lichaam row. No large "Dagboek" title: the segment names the page. From 1100 px: left = moment + groups,
  // right = frequency + Lichaam.
  return (
    <>
      {bar}
      <main className="ui-main jr-sheet" data-state="ready">
        <ScopeSwitch current="journal" />
        <div className="jr-top">
          <Segmented legend={tj.dayLegend} hideLegend name={`${uid}-day`} options={days} value={day} onChange={(v) => setDay(v as JournalDayKey)} className="ui-seg-text jr-day" />
          <p role="status" className="ui-sub jr-status">
            {saving.length > 0 ? tj.saving : status || tj.idle}
          </p>
          {problem && (
            <p className="hm-problem" role="alert">
              {problem}
            </p>
          )}
        </div>
        <div className="ui-cols">
          <div className="ui-col">
            {journal.moments.length > 0 && (
              <Section title={v2.momentHeader(journal.moments[0].date !== journal.today.date)} flush>
                <JournalPrompts moments={journal.moments} onJournal={onMoment} today={journal.today.date} />
              </Section>
            )}
            {JOURNAL_GROUPS.map(group)}
          </div>
          <div className="ui-col">
            <Section title={v2.frequency.title}>
              {insights.kind === "ready" ? (
                <FrequencyStrip journal={insights.journal} today={journal.today.date} />
              ) : insights.kind === "error" ? (
                <p className="ui-sub">{v2.frequency.error}</p>
              ) : (
                <div className="ui-skel jr-freq-skel" role="status" aria-label={v2.loading} />
              )}
            </Section>
            <Section title={v2.body} flush>
              <Link className="ui-rowlink jr-bodyrow" href="/body">
                <span>
                  <b>{v2.spotsMarked(openSpots)}</b>
                </span>
                <Chevron />
              </Link>
            </Section>
          </div>
        </div>
        {fromCheckIn && (
          <Link
            className="ui-btn2 jr-done"
            href="/"
            aria-disabled={saving.length > 0 || undefined}
            onClick={(e) => {
              if (saving.length > 0) e.preventDefault(); // a write is still on its way: stay until it has landed
            }}
          >
            {tj.done}
          </Link>
        )}
      </main>
    </>
  );
}
