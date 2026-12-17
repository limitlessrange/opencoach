"use client";

import Link from "next/link";
import { Fragment, useEffect, useId, useRef, useState } from "react";
import { ApiError, putCheckin, putFollowUp } from "@/lib/api";
import type { Body, BodyAnswer, CheckIn, FollowUp, Journal, TagOption } from "@/lib/api";
import { useT } from "@/components/i18n/LangProvider";
import { partLabel, partPhrase } from "@/lib/bodyParts";
import { localToday } from "@/lib/dates";
import { ANSWERS, ANSWER_WORD, TAG_LABEL, followUpQuestion, spotState, tagLabel } from "@/lib/followUps";
import { plainError } from "@/lib/errors";
import { JournalPrompts } from "@/components/journal/JournalPrompts";
import { Segmented } from "@/components/ui/Segmented";
import { SeverityMark } from "@/components/v2/Marks";
import "./home.css";
import "./page-state.css";

/** Rows the phone shows before "Show all N" (system.md 4.6). */
export const HOME_ROWS = 3;
const SEVERITY_RANK = { MILD: 0, MODERATE: 1, BAD: 2 } as const;

export interface SavedResult {
  /** The check-in the PUT returned, when energy was saved. */
  checkin: CheckIn | null;
  /** The Body the last follow-up PUT returned. */
  body: Body | null;
}

interface Props {
  followUps: FollowUp[];
  tagOptions: TagOption[];
  checkin: CheckIn | null;
  /** Today's date (ISO) for "Yesterday" and "since Thu". */
  today?: string;
  /** The check-in page lists every spot; the home caps the phone list. */
  all?: boolean;
  /**
   * Something was saved (or found already closed): the parent takes the returned values at once and re-reads
   * /api/home quietly for the call. Resolves to whether the re-read landed.
   */
  onSaved: (result: SavedResult) => Promise<boolean>;
  /**
   * The journal (ADR 0010): when given, the panel adds an open moment as a one-tap question and the "Yesterday" link. It
   * is not part of the Save above. `onJournal` takes a returned Journal (null = re-read only).
   */
  journal?: Journal;
  onJournal?: (journal: Journal | null) => Promise<boolean>;
  className?: string;
}

interface Saved {
  answer: BodyAnswer;
  tag: string;
}

/**
 * The morning check-in (ADR 0009 section 7, system.md 4.3): energy and every due spot, ONE Save. Nothing is pre-picked;
 * "All spots since yesterday" answers every spot in one deliberate tap and a spot opens as an exception. The Save label
 * says what it writes and is live. A partial failure keeps the failed answers and a retry sends only those still unsaved.
 */
export function CheckInPanel({ followUps, tagOptions, checkin, today, all = false, onSaved, journal, onJournal, className = "" }: Props) {
  const { home: h, v2 } = useT();
  const t = h.checkIn;
  // §7 CheckIn: energy as five words (Leeg · Moe · Oké · Fris · Vol), values 1..5 as the API stores them.
  const ENERGY = v2.energyWords.map((label, i) => ({ value: String(i + 1), label }));
  const uid = useId();
  const ANSWER_OPTIONS = ANSWERS.map((a) => ({ value: a, label: ANSWER_WORD[a] }));
  const now = today ?? localToday();
  const [seen, setSeen] = useState<FollowUp[]>(followUps);
  const missing = followUps.filter((f) => !seen.some((s) => s.part === f.part));
  if (missing.length > 0) setSeen([...seen, ...missing]); // an answered spot leaves followUps on the re-read; its row stays
  // Worst first (bad > moderate > mild, then the oldest onset), so the rows a phone shows first are the ones that matter.
  const spots = (missing.length > 0 ? [...seen, ...missing] : seen)
    .map((f, i) => ({ f, i }))
    .sort((a, b) => SEVERITY_RANK[b.f.last.severity] - SEVERITY_RANK[a.f.last.severity] || a.f.since.localeCompare(b.f.since) || a.i - b.i)
    .map((x) => x.f);

  const [energy, setEnergy] = useState<number | null>(checkin?.energy ?? null);
  const [savedEnergy, setSavedEnergy] = useState<number | null>(checkin?.energy ?? null);
  const [answers, setAnswers] = useState<Record<string, BodyAnswer>>({});
  const [tags, setTags] = useState<Record<string, string>>({});
  const [saved, setSaved] = useState<Record<string, Saved>>({});
  const [closed, setClosed] = useState<string[]>([]);
  const [failed, setFailed] = useState<string[]>([]);
  const [open, setOpen] = useState<string | null>(null);
  const [expanded, setExpanded] = useState(false);
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState("");
  const [problem, setProblem] = useState("");
  const rows = useRef<Record<string, HTMLButtonElement | null>>({});
  const focusIn = useRef<string | null>(null);

  useEffect(() => {
    if (focusIn.current === null) return;
    const part = focusIn.current;
    focusIn.current = null;
    document.getElementById(`${uid}-why-${part}`)?.querySelector<HTMLElement>("input:checked, input")?.focus();
  });

  // A saved spot is done for today (the backend closed its follow-up): it is locked, so a later Save never re-sends it.
  const live = spots.filter((s) => !closed.includes(s.part) && saved[s.part] === undefined);
  const unsaved = live.filter((s) => answers[s.part] !== undefined);
  const n = unsaved.length;
  const energyChanged = energy !== null && energy !== savedEnergy;
  const label = n === 0 ? t.saveEnergy : t.saveAnswers(n);

  const answered = live.map((s) => answers[s.part]);
  const everyone = answered.length > 0 && answered.every((a) => a !== undefined && a === answered[0]) ? answered[0] : null;

  function toggle(part: string) {
    if (open === part) {
      setOpen(null);
      rows.current[part]?.focus();
    } else {
      setOpen(part);
      focusIn.current = part;
    }
  }

  function closeFrom(part: string) {
    setOpen(null);
    rows.current[part]?.focus();
  }

  async function save() {
    if (busy || (n === 0 && !energyChanged)) return;
    setBusy(true);
    setStatus("");
    setProblem("");
    let firstError: unknown = null;
    let savedCheckin: CheckIn | null = null;
    let lastBody: Body | null = null;
    let energyFailed = false;
    const failedNow: string[] = [];
    const closedNow: string[] = [];
    let done = 0;

    if (energyChanged) {
      try {
        savedCheckin = await putCheckin({ energy });
        setSavedEnergy(savedCheckin.energy);
        setEnergy(savedCheckin.energy);
        done += 1;
      } catch (e) {
        energyFailed = true;
        firstError = e;
      }
    }
    // One after the other: the Body of the last answer is the final state of today.
    for (const spot of unsaved) {
      const answer = answers[spot.part];
      const tag = tags[spot.part] ?? "";
      try {
        lastBody = await putFollowUp(spot.part, answer, tag ? Number(tag) : null);
        setSaved((s) => ({ ...s, [spot.part]: { answer, tag } }));
        done += 1;
      } catch (e) {
        if (e instanceof ApiError && e.status === 409 && e.code === "NO_FOLLOW_UP") {
          closedNow.push(spot.part); // already closed elsewhere: nothing to answer, not a failure
        } else {
          failedNow.push(spot.part);
          firstError ??= e;
        }
      }
    }
    setFailed(failedNow);
    if (closedNow.length > 0) setClosed((c) => [...c, ...closedNow]);

    const failures = [...(energyFailed ? [t.yourEnergy] : []), ...failedNow.map((p) => partPhrase(p))];
    if (failures.length > 0) {
      const why = plainError(firstError, "");
      const kept = energyFailed ? t.keptEnergy : t.keptSpots;
      setProblem(t.problem(why, done > 0, failures.join(", "), kept));
    } else {
      setStatus(done > 0 ? t.statusSaved : t.statusClosed);
    }
    setBusy(false); // the quiet re-read below never holds the button
    if (done > 0 || closedNow.length > 0) {
      const refreshed = await onSaved({ checkin: savedCheckin, body: lastBody });
      if (failures.length === 0 && done > 0 && refreshed) setStatus(t.statusUpdated);
    }
  }

  const capped = !all && spots.length > HOME_ROWS;
  const shownNote = spots.length === 0 ? t.noSpots : t.spotsToCheck(spots.length);

  const spotsBlock = (
    <Fragment key="spots">
      {spots.length > 0 && (
        <ul className="ui-spots" id={`${uid}-spots`}>
          {spots.map((s, i) => {
            const a = answers[s.part];
            const isClosed = closed.includes(s.part);
            const isSaved = saved[s.part] !== undefined;
            const isOpen = open === s.part && !isClosed && !isSaved;
            const hide = capped && !expanded && i >= HOME_ROWS;
            const value = isClosed ? t.valueClosed : isSaved ? t.valueSaved(ANSWER_WORD[saved[s.part].answer]) : a === undefined ? t.valueNotYet : failed.includes(s.part) ? t.valueNotSaved(ANSWER_WORD[a]) : ANSWER_WORD[a];
            return (
              <li key={s.part} className={hide ? "ui-wide-only" : undefined} onKeyDown={(e) => e.key === "Escape" && isOpen && !(e.target instanceof HTMLSelectElement) && closeFrom(s.part)}>
                <button
                  type="button"
                  className="ui-spot"
                  aria-expanded={isOpen}
                  aria-controls={`${uid}-why-${s.part}`}
                  disabled={isClosed || isSaved}
                  ref={(el) => {
                    rows.current[s.part] = el;
                  }}
                  onClick={() => toggle(s.part)}
                >
                  <SeverityMark severity={s.last.severity} />
                  <span className="ui-spot-name">
                    {partLabel(s.part)}
                    <span className="ui-sub">{spotState(s, now)}</span>
                  </span>
                  <span className="ui-spot-val" data-set={a !== undefined || isClosed || isSaved ? "" : undefined} data-failed={failed.includes(s.part) ? "" : undefined}>
                    {value}
                  </span>
                </button>
                {isOpen && (
                  <div className="ui-why" id={`${uid}-why-${s.part}`}>
                    <Segmented legend={followUpQuestion(s, now)} name={`${uid}-a-${s.part}`} options={ANSWER_OPTIONS} value={a ?? null} onChange={(v) => setAnswers((m) => ({ ...m, [s.part]: v as BodyAnswer }))} />
                    {a !== undefined && tagOptions.length > 0 && (
                      <label className="hm-tag">
                        <span className="ui-sub">{t.tagOptional(TAG_LABEL[a])}</span>
                        <select value={tags[s.part] ?? ""} onChange={(e) => setTags((m) => ({ ...m, [s.part]: e.target.value }))}>
                          <option value="">{t.noIdea}</option>
                          {tagOptions.map((t) => (
                            <option key={t.activityId} value={t.activityId}>
                              {tagLabel(t)}
                            </option>
                          ))}
                        </select>
                      </label>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
      {capped && (
        <button
          type="button"
          className="ui-link ui-phone-only ui-ci-more hm-more"
          aria-expanded={expanded}
          aria-controls={`${uid}-spots`}
          onClick={() => {
            if (expanded && spots.findIndex((x) => x.part === open) >= HOME_ROWS) setOpen(null);
            setExpanded(!expanded);
          }}
        >
          {expanded ? t.showFewer : t.showAll(spots.length)}
        </button>
      )}
    </Fragment>
  );
  const saveBlock = (
    <Fragment key="save">
      <div className="ui-ci-save">
        <button type="button" className="ui-btn" aria-live="polite" disabled={busy || (n === 0 && !energyChanged)} onClick={() => void save()}>
          {busy ? t.saving : label}
        </button>
        <p className="ui-sub">
          {n === 0 && !energyChanged ? status || t.hintIdle : t.hintBusy}
        </p>
        {problem && (
          <p className="hm-problem" role="alert">
            {problem}
          </p>
        )}
      </div>
    </Fragment>
  );

  // The journal (ADR 0010 section 8) is not part of the Save: it follows it. Today adds the journal row; the check-in page
  // lists every moment and "Yesterday: anything to add?".
  const journalBlock = journal && onJournal ? <JournalPrompts moments={journal.moments} onJournal={onJournal} yesterdayLink={all} today={journal.today.date} log={all ? undefined : journal} /> : null;

  // v2 (§3, mock `today`): "Jouw ochtend" over one panel; energy, the spots, then ONE ink Save, then the journal moment.
  return (
    <section className={`ui-sec hm-ci ${className}`.trim()} aria-labelledby={`${uid}-title`} id="check-in" data-spots={spots.length > 0 ? "some" : "none"}>
      <div className="ui-sec-h">
        <h2 id={`${uid}-title`}>{all ? t.title : v2.yourMorning}</h2>
        {!all && (
          <Link className="ui-sec-link" href="/check-in">
            {v2.showAll}
          </Link>
        )}
      </div>
      <div className="ui-panel ui-ci">
        <p className="ui-sub ui-ci-note">{shownNote}</p>
        <div className="ui-ci-energy">
          <Segmented className="ui-seg-energy" legend={t.energyLegend} name={`${uid}-energy`} options={ENERGY} value={energy === null ? null : String(energy)} onChange={(v) => setEnergy(Number(v))} />
        </div>
        {live.length > 0 && (
          <div className="ui-ci-all">
            <Segmented
              legend={t.allLegend}
              name={`${uid}-all`}
              options={ANSWER_OPTIONS}
              value={everyone}
              onChange={(v) => {
                const a = v as BodyAnswer;
                setAnswers(Object.fromEntries(live.map((s) => [s.part, a])));
              }}
            />
          </div>
        )}
        {spotsBlock}
        {saveBlock}
      </div>
      {journalBlock && <div className="ui-panel ui-flush hm-journal">{journalBlock}</div>}
    </section>
  );
}
