"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { Fragment, useEffect, useLayoutEffect, useRef, useState } from "react";
import { LogBlock } from "@/components/weight/LogBlock";
import { useDayLog, type LogDay } from "@/components/weight/useDayLog";
import { logLine } from "@/lib/burned";
import { ifLeft } from "@/lib/leftFocus";
import { DomainBand, EmptyFrame } from "@/components/status/DomainBand";
import { CameraIcon } from "@/components/ui/CameraIcon";
import { Chevron } from "@/components/ui/Chevron";
import { GlobalActions } from "@/components/ui/GlobalActions";
import { useSidebar } from "@/components/ui/useSidebar";
import { useWidth } from "@/components/week/useWidth";
import { useDayChange } from "@/components/useDayChange";
import { ApiError, COPY_STALE, copyFood, getFoodDay, patchFoodEntry, putFoodDay, type FoodDay, type FoodEntry, type FoodPlannedMeal, type FoodSlot } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { dateLabel, dayLede, garminGroups, kcalN, kcalOrDash, knownSource, lowerFirst, macroLine, mealNames, meter, nb, pendingPlanned, SLOTS, sameCandidates, sameRows, slotGroups, slotMacroParts, unknownMacrosLine, weekLine, type SameRow } from "@/lib/food";
import { loadError } from "@/lib/errors";
import { saveableOf } from "@/lib/savedMeals";
import { onRefresh } from "@/lib/refresh";
import { AddPanel } from "./AddPanel";
import { hasKeptInput, draftFor } from "./addDraft";
import { useDescribeAvailable } from "./DescribePane";
import { EntryEditor, EntryRow, GarminRow } from "./Entries";
import { Attribution, Nums } from "./FoodBits";
import { MicrosDay } from "./Micros";
import { NovaDay } from "./Nova";
import type { NutritionForm } from "./NutritionFields";
import { PlannedRow } from "./PlannedRow";
import { SameRowView } from "./SameRow";
import { SaveMealForm } from "./SaveMealForm";
import { SlotVerbs } from "./SlotVerbs";
import { UndoVerb } from "./UndoVerb";
import { useF } from "./useF";
import { useFoodDay } from "./useFoodDay";
import { useSavedMeals } from "./useSavedMeals";
import { useShownDay, useStayed } from "./useShownDay";
import "@/components/week/week.css";
import "./food.css";

/** Content width from which the add flow docks beside the day (food.md 3.2; px = pt like the app). */
export const DOCK_MIN = 940;

/** Eyebrow, then the day stepper: ‹ = previous day, › = next day (hidden on today, its width kept), no future days. */
function Stepper({ date, isToday }: { date: string; isToday: boolean }) {
  const { f } = useF();
  const next = addDays(date, 1);
  const nextHref = next >= localToday() ? "/food" : `/food?date=${next}`;
  return (
    <nav className="fd-stepper" aria-label={f("food.title")}>
      <Link className="fd-step" href={`/food?date=${addDays(date, -1)}`} aria-label={f("food.prevDay")}>
        <span aria-hidden="true">‹</span>
      </Link>
      <span className="fd-stepdate">{dateLabel(date)}</span>
      <Link className="fd-step" href={nextHref} aria-label={f("food.nextDay")} aria-hidden={isToday || undefined} tabIndex={isToday ? -1 : undefined} style={isToday ? { visibility: "hidden" } : undefined}>
        <span aria-hidden="true">›</span>
      </Link>
    </nav>
  );
}

/** `asH1`: the error state has no lede, so the eyebrow line is the page's h1. Another day's eyebrow is "Eten" alone: the stepper names the date. */
function Top({ date, isToday, asH1 = false, bare = false }: { date: string; isToday: boolean; asH1?: boolean; bare?: boolean }) {
  const { f } = useF();
  const Eyebrow = asH1 ? "h1" : "p";
  // "Eten · vandaag" is one line: where the stepper leaves no room for both, only "Eten" shows (the stepper names the day; #192)
  const [word, day] = (isToday ? f("food.eyebrow.today") : f("food.title")).split(" · ");
  return (
    <>
      {/* Eten is a tab root (ADR 0028): no back link, only the global actions. */}
      <div className="fd-headrow">
        <GlobalActions />
      </div>
      <div className="fd-top">
        {/* `bare`: the empty page's header band holds the eyebrow (its shape and word); only the stepper stays here */}
        {bare ? (
          <span />
        ) : (
          <Eyebrow className="fd-eyebrow fd-eyebrow-1">
            <span>{word}</span>
            {day && <> <span>· {day}</span></>}
          </Eyebrow>
        )}
        <Stepper date={date} isToday={isToday} />
      </div>
    </>
  );
}

function Loading({ date, isToday }: { date: string; isToday: boolean }) {
  const { t } = useF();
  return (
    <main className="fd-page" data-state="loading" aria-busy="true">
      <p role="status" className="ui-sr">
        {t.status.loading}
      </p>
      <Top date={date} isToday={isToday} />
      <div className="ui-skel fd-skel-lede" />
      <div className="ui-skel fd-skel-meter" />
      <div className="ui-skel fd-skel-cap" />
      <div className="ui-skel fd-skel-macros" />
      <div className="ui-skel fd-skel-door" />
      <div className="ui-skel fd-skel-door" />
      {Array.from({ length: 6 }, (_, i) => (
        <div key={i} className="ui-skel fd-skel-row" />
      ))}
    </main>
  );
}

function Meter({ day }: { day: FoodDay }) {
  const { f } = useF();
  const m = meter(day);
  if (m === null || day.target === null) return null;
  const eaten = kcalN(day.totals.kcal);
  const target = kcalN(day.target.kcal);
  return (
    <div className="fd-meter">
      <div className="fd-bar" role="img" aria-label={nb(f("food.meter.spoken", { eaten, target }))}>
        <i style={{ width: `${(m.fill * 100).toFixed(2)}%` }} />
        <b style={{ left: `calc(${(m.tick * 100).toFixed(2)}% - 0.75px)` }} />
      </div>
      <p className="fd-caps" aria-hidden="true">
        <span>{nb(f("food.meter.eaten", { kcal: eaten }))}</span>
        <span>{nb(f("food.meter.target", { kcal: target }))}</span>
      </p>
    </div>
  );
}

function IncompleteToggle({ day, onSaved }: { day: FoodDay; onSaved: () => void }) {
  const { f } = useF();
  const [local, setLocal] = useState<boolean | null>(null);
  const [failed, setFailed] = useState<boolean | null>(null);
  // a read that says something else takes over; the box itself stays (and its focus with it)
  const [seen, setSeen] = useState(day.incomplete);
  if (seen !== day.incomplete) {
    setSeen(day.incomplete);
    setLocal(null);
    setFailed(null);
  }
  const checked = local ?? day.incomplete;

  async function save(value: boolean) {
    setLocal(value);
    setFailed(null);
    try {
      await putFoodDay(day.date, value);
    } catch {
      setLocal(null); // the box reverts
      setFailed(value);
      return;
    }
    onSaved();
  }

  return (
    <div className="fd-incomplete">
      <label className="fd-check">
        <input id="fd-incomplete-box" type="checkbox" checked={checked} aria-describedby="fd-incomplete-note" onChange={(e) => void save(e.target.checked)} />
        <span>{f("food.incomplete")}</span>
      </label>
      <p className="fa-foot2" id="fd-incomplete-note">
        {f("food.incompleteNote")}
      </p>
      {failed !== null && (
        <p className="fa-err" role="alert">
          {f("food.saveFailed")} ·{" "}
          <button type="button" className="wk-textbtn fa-verb" onClick={() => void save(failed)}>
            {f("food.saveRetry")}
          </button>
        </p>
      )}
    </div>
  );
}

/**
 * F19.1: the slot's macro footnote under its head (not inside the h2). Each part is an inline-block that keeps its " ·" at
 * its end, so no line starts with a dot and a part never splits; read aloud as "a, b, c" (the dot is hidden, a comma is read).
 */
function SlotMacros({ parts }: { parts: string[] }) {
  if (parts.length === 0) return null;
  return (
    <p className="fd-slotmacros">
      {parts.map((part, i) => (
        <Fragment key={i}>
          {i > 0 && " "}
          <span className="fd-part">
            {part}
            {i < parts.length - 1 && (
              <>
                <span aria-hidden="true"> ·</span>
                <span className="ui-sr">,</span>
              </>
            )}
          </span>
        </Fragment>
      ))}
    </p>
  );
}

function GarminGroup({ head, note, entries, verb, onToggle }: { head: string; note: string; entries: FoodEntry[]; verb: (e: FoodEntry) => "hide" | "show" | null; onToggle: (e: FoodEntry, hidden: boolean) => Promise<boolean> }) {
  const [open, setOpen] = useState(false);
  return (
    <section className="fd-group">
      <button type="button" className="fd-grouphead" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        <span>{head}</span>
        <span className="fd-chev" aria-hidden="true">
          <Chevron />
        </span>
      </button>
      {open && (
        <div className="fd-groupbody">
          <p className="fa-foot2">{note}</p>
          <ul className="fd-glist">
            {entries.map((e) => (
              <GarminRow key={e.id} entry={e} verb={verb(e)} onToggle={onToggle} />
            ))}
          </ul>
        </div>
      )}
    </section>
  );
}

/**
 * Yesterday's day for the "Ook vandaag" previews: read once per visit and again on a reload (the refresh announcement, D75 section 2),
 * only once a slot of today can offer a copy (silent on error).
 */
function useYesterday(want: boolean, today: string | null): FoodDay | null {
  const [yesterday, setYesterday] = useState<FoodDay | null>(null);
  const [round, setRound] = useState(0);
  const asked = useRef(-1);
  const reads = useRef(0);
  useEffect(() => onRefresh("food", () => setRound((n) => n + 1)), []);
  useEffect(() => {
    if (!want || today === null || asked.current === round) return;
    asked.current = round;
    const read = ++reads.current;
    getFoodDay(addDays(today, -1)).then(
      (d) => {
        if (read === reads.current) setYesterday(d);
      },
      () => undefined,
    );
  }, [want, today, round]);
  return yesterday;
}

/** The day's own answer as `useDayLog` reads it (ADR 0022 F40). */
const foodLogDay = (day: FoodDay, date: string): LogDay | null => (day.date === date ? { logStatus: day.logStatus, isToday: day.date >= localToday() } : null);

/** Eten, the day page (food.md 3): lede, meter, macro line, the target door, the log by slot, Garmin groups, the incomplete toggle. */
function FoodDayPage({ date, keepDay }: { date: string | null; keepDay: (day: string) => void }) {
  const { f, w, t } = useF();
  const router = useRouter();
  const { state, refreshFailed, reread, rereadDay, rereadStored, retry } = useFoodDay(date);
  const dayLog = useDayLog<FoodDay>(rereadStored, state.kind === "ready" ? state.day : null, false, foodLogDay);
  // the line goes (a day that reads "not everything logged" has none): focus on its button goes to the tick, never to the page top
  const logFocused = useRef(false);
  useLayoutEffect(() => {
    if (logFocused.current && !document.querySelector(".be-logbtn")) {
      logFocused.current = false;
      document.getElementById("fd-incomplete-box")?.focus();
    }
  });
  const [rootRef, width] = useWidth();
  const docked = useSidebar() && width >= DOCK_MIN;
  const [openId, setOpenId] = useState<number | null>(null);
  // `undo` (F20): the ids a copy created; it belongs to its notice and goes when the notice is replaced (no timer, D3)
  const [notice, setNotice] = useState<{ slot: FoodSlot | null; text: string; focus: boolean; undo?: { ids: number[]; name: string } } | null>(null);
  const [focusId, setFocusId] = useState<number | null>(null);
  const [copying, setCopying] = useState<FoodSlot | null>(null);
  const [copyFailed, setCopyFailed] = useState<FoodSlot | null>(null);
  const [focusSame, setFocusSame] = useState<{ slot: FoodSlot; n: number } | null>(null);
  const noticeRef = useRef<HTMLParagraphElement>(null);
  // D97: "Mijn maaltijden", read with the day page; one open form per page (the save form or an entry editor)
  const saved = useSavedMeals();
  const [saveSlot, setSaveSlot] = useState<FoodSlot | null>(null);
  const [mealSavedN, setMealSavedN] = useState(0);
  const [staleSlot, setStaleSlot] = useState<FoodSlot | null>(null);
  const [focusVerb, setFocusVerb] = useState<{ slot: FoodSlot; n: number } | null>(null);
  useEffect(() => {
    if (focusVerb !== null) document.getElementById(`fd-savemeal-${focusVerb.slot}`)?.focus();
  }, [focusVerb]);
  const [quick, setQuick] = useState<{ n: number; form: Partial<NutritionForm> } | null>(null);
  // F17.4: "Foto" is offered only when describing is possible (coach on, model linked)
  const canDescribe = useDescribeAvailable();
  // after a delete or an add on this page the focus goes to the notice that says so (food.md 12)
  useEffect(() => {
    if (notice?.focus) noticeRef.current?.focus();
  }, [notice]);
  // after an undo of a copy the focus returns to "Ook vandaag" (D75 section 8)
  useEffect(() => {
    if (focusSame !== null) document.getElementById(`fd-same-${focusSame.slot}`)?.focus();
  }, [focusSame]);
  const isToday = date === null;
  const base = date ?? (state.kind === "ready" ? state.day.date : localToday());
  const readyDay = state.kind === "ready" ? state.day : null;
  // ADR 0048 R27: today's page left open over midnight reads the new day, quietly. Typed text is never thrown away: while an entry editor,
  // a meal being saved, a quick add or a typed draft in the docked panel is open, the new day waits (`due`) and is read when they have
  // closed (checked after every render). A chosen date keeps its date and only draws its stepper and "today" again. When something was
  // SAVED on the old day meanwhile, that day stays in view instead (`stayed`, #280): on the new day it could not be seen.
  const due = useRef(false);
  const quickOpen = useRef(false); // `quick` itself stays set after its add: the panel tells two requests apart by its number
  const formOpen = () =>
    openId !== null || saveSlot !== null || (docked && (quickOpen.current || hasKeptInput(draftFor(readyDay?.date ?? base))));
  useDayChange(() => {
    if (date !== null) return;
    if (formOpen()) due.current = true;
    else void reread();
  });
  const readDue = () => {
    if (!due.current || formOpen()) return;
    due.current = false;
    void reread();
  };
  useEffect(readDue);
  /** After a save on this page: true when it was made on yesterday's day after midnight, so the page goes on as that day's (which reads it). */
  const stays = useStayed({ date, onScreen: readyDay?.date ?? null, reread, keepDay });
  const stayed = (): boolean => {
    const kept = stays();
    if (kept) due.current = false;
    return kept;
  };
  /** The read after a write on this page: the day it was written on. */
  const rereadSaved = async () => {
    if (!stayed()) await reread();
  };
  // the slot times come from the page clock (food.md 4.2); yesterday is read once a copy row is possible at all
  const yesterday = useYesterday(isToday && readyDay !== null && sameCandidates(readyDay, new Date()).length > 0, readyDay?.date ?? null);

  if (state.kind === "loading") return <Loading date={base} isToday={isToday} />;
  if (state.kind === "error") {
    return (
      <main className="fd-page" data-state="error">
        <Top date={base} isToday={isToday} asH1 />
        <p className="fd-problem" role="alert">
          {loadError(state.error, f("food.loadError"))}
        </p>
        <button type="button" className="wk-primary fd-retry" onClick={retry}>
          {f("food.retry")}
        </button>
      </main>
    );
  }

  const { day } = state;
  const logKind = logLine(day, false);
  const lede = dayLede(f, day, isToday);
  const macros = macroLine(f, day);
  const unknownLine = unknownMacrosLine(f, day);
  const groups = slotGroups(day);
  // a re-read that left nothing to save in the slot ends its form (it would reopen by itself at the next entry there)
  if (saveSlot !== null && !groups.some((g) => g.slot === saveSlot && saveableOf(g.entries).length > 0)) {
    setSaveSlot(null);
    if (staleSlot === saveSlot) {
      // a stale answer was on screen when another read took the last entry: its line still says why nothing was saved
      setStaleSlot(null);
      setNotice({ slot: groups.some((g) => g.slot === saveSlot) ? saveSlot : null, text: f("error.MEAL_STALE"), focus: true });
    }
  }
  const { notCounted, hidden } = garminGroups(day);
  const unloggedPlanned = day.plannedMeals.filter((p) => !p.logged);
  const addHref = isToday ? "/food/add" : `/food/add?date=${day.date}`;
  const slotName = (s: FoodSlot) => lowerFirst(w(`meal.${s}`));

  const toggleGarmin = async (entry: FoodEntry, hide: boolean): Promise<boolean> => {
    try {
      await patchFoodEntry(entry.id, { hidden: hide });
      await rereadSaved();
      return true;
    } catch {
      return false;
    }
  };
  const added = (name: string, slot: FoodSlot) => {
    setNotice({ slot, text: f("food.added", { name: name.trim() || f("food.entry.unnamed"), slot: slotName(slot) }), focus: true });
    void rereadSaved();
  };
  const made = (slot: FoodSlot, text: string) => {
    setNotice({ slot, text, focus: true });
    void rereadSaved();
  };
  // F20 / D75: "Ook vandaag" = one POST (one transaction), re-read, say what was added with the undo; 409 = changed meanwhile
  const copy = async (row: SameRow) => {
    setCopying(row.slot);
    setCopyFailed(null);
    try {
      const { entries } = await copyFood(day.date, addDays(day.date, -1), row.slot);
      await rereadSaved();
      const names = mealNames(f, entries);
      setNotice({ slot: row.slot, text: f("food.added", { name: names, slot: slotName(row.slot) }), focus: true, undo: { ids: entries.map((e) => e.id), name: names } });
    } catch (e) {
      if (e instanceof ApiError && (e.code === COPY_STALE || e.status === 409)) {
        await rereadSaved();
        setNotice({ slot: row.slot, text: f("error.COPY_STALE"), focus: true });
      } else setCopyFailed(row.slot);
    } finally {
      setCopying(null);
    }
  };
  const undone = async (slot: FoodSlot, name: string) => {
    // the day that stays after midnight has no "Ook vandaag" row to go back to: there the line takes the focus
    const kept = stayed();
    if (!kept) await reread();
    setNotice({ slot, text: f("food.deleted", { name }), focus: kept || !isToday });
    if (!kept && isToday) setFocusSame((p) => ({ slot, n: (p?.n ?? 0) + 1 }));
  };
  const open = (id: number) => {
    setFocusId(null);
    setSaveSlot(null);
    setOpenId(id);
    // editing a copied entry ends the undo with its result line
    setNotice((n) => (n?.undo ? { ...n, undo: undefined } : n));
  };
  /** Opslaan / Annuleren: back to the row that was opened. */
  const closeEditor = (id: number) => {
    setOpenId(null);
    setFocusId(id);
  };
  // A planned meal without calories cannot be one tap (F1.6): Snel with the name, docked in the panel or on the add page.
  const noKcal = (meal: FoodPlannedMeal) => {
    if (docked) {
      quickOpen.current = true;
      setQuick((q) => ({ n: (q?.n ?? 0) + 1, form: { name: meal.recipeName } }));
    } else router.push(`/food/add?${isToday ? "" : `date=${day.date}&`}name=${encodeURIComponent(meal.recipeName)}`);
  };
  const closeAndReread = (id: number) => {
    closeEditor(id);
    void rereadSaved();
  };
  const noticeEl = notice && (
    <>
      <p className="fd-notice" role="status" tabIndex={-1} ref={noticeRef}>
        {notice.text}
      </p>
      {notice.undo && notice.slot && <UndoVerb key={notice.undo.ids.join(",")} ids={notice.undo.ids} name={notice.undo.name} onUndone={() => void undone(notice.slot as FoodSlot, notice.undo?.name ?? "")} />}
    </>
  );
  // D75 section 2: today's empty, started slots with a copyable yesterday get a "Gisteren ... Ook vandaag" row (and so a slot head)
  const same = isToday ? sameRows(day, yesterday, new Date()) : [];
  const sections = SLOTS.flatMap((slot) => {
    const g = groups.find((x) => x.slot === slot);
    const s = same.find((x) => x.slot === slot);
    return g || s ? [{ slot, g, s }] : [];
  });
  // a notice for a slot that has no section any more (the last entry was deleted) stands above the log
  const orphan = notice && !sections.some((x) => x.slot === notice.slot);

  const log = (
    <div className="fd-log">
      {orphan && noticeEl}
      {sections.map(({ slot, g, s }) =>
        !g && s ? (
          <section key={slot} className="fd-slot" aria-labelledby={`fd-slot-${slot}`}>
            <div className="fd-slothead">
              <h2 id={`fd-slot-${slot}`}>
                <span className="fd-slotname">{w(`meal.${slot}`)}</span>
              </h2>
            </div>
            {notice?.slot === slot && noticeEl}
            <ul className="fd-entries">
              <SameRowView row={s} busy={copying === slot} error={copyFailed === slot} onCopy={() => void copy(s)} />
            </ul>
          </section>
        ) : g ? (
        <section key={g.slot} className="fd-slot" aria-labelledby={`fd-slot-${g.slot}`}>
          <div className="fd-slothead">
            <h2 id={`fd-slot-${g.slot}`}>
              <span className="fd-slotname">{w(`meal.${g.slot}`)}</span>{" "}
              {g.total !== null && <span className="fd-slottotal num">{kcalOrDash(f, g.total)}</span>}
            </h2>
            <SlotMacros parts={slotMacroParts(f, day, g.entries)} />
          </div>
          {notice?.slot === g.slot && noticeEl}
          <ul className="fd-entries">
            {/* ADR 0022 F31.3 (D95): an unlogged planned or fixed meal is the first row of its slot */}
            {g.planned.map((p) => (
              <PlannedRow key={p.fixedMealId ?? p.plannedMealId} meal={p} date={day.date} variant="page" onAdded={added} onNoKcal={noKcal} onChanged={rereadSaved} />
            ))}
            {/* F35.5d: a slot that only holds skipped meals still offers the copy row */}
            {s && <SameRowView row={s} busy={copying === slot} error={copyFailed === slot} onCopy={() => void copy(s)} />}
            {g.entries.map((e) =>
              e.source === "GARMIN" ? (
                <GarminRow key={e.id} entry={e} verb="hide" onToggle={toggleGarmin} counts={day.intakeSource === "GARMIN"} />
              ) : openId === e.id ? (
                <EntryEditor
                  key={e.id}
                  entry={e}
                  onClose={() => closeEditor(e.id)}
                  onSaved={() => closeAndReread(e.id)}
                  onDeleted={(del) => {
                    setNotice({ slot: del.slot, text: f("food.deleted", { name: del.name.trim() || f("food.entry.unnamed") }), focus: true });
                    setOpenId(null);
                    void rereadSaved();
                  }}
                  onGone={(gone) => {
                    setNotice({ slot: gone.slot, text: f("error.ENTRY_NOT_FOUND"), focus: true });
                    setOpenId(null);
                    void rereadSaved();
                  }}
                />
              ) : (
                <EntryRow key={e.id} entry={e} onOpen={() => open(e.id)} focusOnMount={focusId === e.id} />
              ),
            )}
          </ul>
          {g.entries.length > 0 &&
            (saveSlot === g.slot ? (
              <div className="fd-makefixed">
                <SaveMealForm
                  slot={g.slot}
                  entries={g.entries}
                  // after midnight the dated page reads its own day; when nothing is left to save there, this page ends the form (above)
                  reread={async () => (stayed() ? null : rereadDay())}
                  onClose={() => {
                    setSaveSlot(null);
                    setStaleSlot(null); // Annuleren: no old stale line comes back later
                    setFocusVerb((p) => ({ slot: g.slot, n: (p?.n ?? 0) + 1 }));
                  }}
                  onStored={() => void saved.reload()}
                  onStale={(on) => setStaleSlot(on ? g.slot : null)}
                  onSaved={(name) => {
                    stayed(); // its line and its slot are on the day it was made from (R27); before midnight there is nothing to read
                    setSaveSlot(null);
                    setNotice({ slot: g.slot, text: f("food.meals.saved", { name }), focus: true });
                    setMealSavedN((n) => n + 1);
                  }}
                  onStaleClosed={(text) => {
                    setSaveSlot(null);
                    setNotice({ slot: g.slot, text, focus: true });
                  }}
                />
              </div>
            ) : (
              <SlotVerbs
                slot={g.slot}
                entries={g.entries}
                planned={g.planned.filter(pendingPlanned)}
                meals={saved.state}
                onMadeFixed={made}
                onSave={() => {
                  setOpenId(null);
                  setStaleSlot(null); // a newly opened form starts without the stale answer of an earlier one
                  setSaveSlot(g.slot);
                }}
              />
            ))}
        </section>
        ) : null,
      )}
    </div>
  );

  // V5-2 §15.6: nothing logged and no day target = no data yet: the header band, one Primary and an empty first card
  const empty = day.intakeSource === "NONE" && day.target === null && day.entries.length === 0;
  const ledeEl = (
    <h1 className="fd-lede">
      <span className="fd-head">
        <Nums text={nb(lede.head)} />
      </span>
      {lede.tail && (
        <>
          {" "}
          <span className="fd-tail">
            <Nums text={nb(lede.tail)} />
          </span>
        </>
      )}
    </h1>
  );
  // "Eten toevoegen" (Primary) and "Foto": under the lede; on the empty page they sit inside the header band (V5-2 §15.6)
  const addRow = !docked && (
    <div className="fd-addrow">
      <Link className="wk-primary fd-addbtn" href={addHref}>
        {f("food.add")}
      </Link>
      {/* F17.6: "Foto" on narrow layouts only (the wide layout shows the add panel), and only once describing is known to work */}
      {canDescribe && (
        <Link className="wk-outline fd-photobtn" href={`${addHref}${isToday ? "?" : "&"}photo=1`} aria-label={f("food.addPhoto.spoken")}>
          <CameraIcon />
          {f("food.addPhoto")}
        </Link>
      )}
    </div>
  );
  const left = (
    <>
      {empty ? (
        <DomainBand domain="food" word={f("food.title")} lede={nb(lede.head)}>
          {addRow}
        </DomainBand>
      ) : (
        ledeEl
      )}
      {empty ? <EmptyFrame kind="bar" caption={f("target.ledeNone")} /> : <Meter day={day} />}
      {/* F23 (D77 section 4): one plain sentence under the meter; the server decides when (weekBalance non-null); no live region, no colour */}
      {day.weekBalance && (
        <p className="fd-macros fd-week" data-testid="week-balance">
          <Nums text={weekLine(f, day.weekBalance)} />
        </p>
      )}
      {macros && (
        <p className="fd-macros">
          {/* nb() turned " · " into NBSP + "· ": split after that dot (it stays with the part before it), one no-wrap span per part (F33.3) */}
          {nb(macros)
            .split(/(?<=\xA0·) /)
            .map((part, i) => (
              <Fragment key={i}>
                {i > 0 && " "}
                <span className="fd-nw">
                  <Nums text={part} />
                </span>
              </Fragment>
            ))}
        </p>
      )}
      {macros && unknownLine && <p className="fa-foot2">{unknownLine}</p>}
      {day.intakeSource === "GARMIN" && <p className="fd-source">{f("food.garmin.source")}</p>}
      <Link className="fd-door" href="/food/target">
        <b>{f("food.targetRow")}</b>
        <span>{f(`food.targetRow.${knownSource(day.target) ?? "NONE"}`)}</span>
        <Chevron />
      </Link>
      {!empty && addRow}
      {log}
      {notCounted.length > 0 && (
        <GarminGroup
          head={`${f("food.garmin.notCounted")} · ${f("food.garmin.notCountedCount", { n: notCounted.length })}`}
          note={f("food.garmin.notCountedNote")}
          entries={notCounted}
          verb={() => "hide"}
          onToggle={toggleGarmin}
        />
      )}
      {hidden.length > 0 && (
        <GarminGroup
          head={hidden.length === 1 ? f("food.garmin.hidden.one") : f("food.garmin.hidden.other", { n: hidden.length })}
          note={f("food.garmin.hideNote")}
          entries={hidden}
          verb={(e) => (e.invalid ? null : "show")}
          onToggle={toggleGarmin}
        />
      )}
      {/* ADR 0022 F40: the day's log state, only on a day before today, right above the tick (MARKED: the tick says it) */}
      {!isToday && logKind !== null && logKind !== "marked" && (
        <LogBlock
          date={day.date}
          kind={logKind}
          intakeKcal={day.totals.kcal}
          log={dayLog}
          onFocus={() => {
            logFocused.current = true;
          }}
          onBlur={(e) =>
            ifLeft(e.currentTarget, () => {
              logFocused.current = false;
            })
          }
        />
      )}
      {/* a tap on the tick reads the day again, so the line above follows it */}
      {day.intakeSource !== "NONE" && <IncompleteToggle key={day.date} day={day} onSaved={() => (isToday ? void stayed() : void rereadSaved())} />}
      {/* ADR 0041 section 8: vitamins and minerals after the meals (the meter, "Je dagdoel" and the add row stay the first read), before the OFF credit */}
      {/* ADR 0042 section 8: the ultra-processed share goes directly before the vitamins and minerals */}
      <NovaDay day={day} />
      <MicrosDay day={day} wide={docked} />
      {day.offAttribution && <Attribution />}
    </>
  );

  return (
    <main className="fd-page" data-state="ready" data-wide={docked || undefined} ref={rootRef}>
      {/* a failed read after "Ik heb alles ingevuld" is said at that button (as on Gewicht), not a second time up here */}
      {refreshFailed && dayLog.saving?.phase !== "READ_FAILED" && (
        <p className="ui-sub" role="status">
          {t.status.refreshFailed}
        </p>
      )}
      {!docked && <Top date={day.date} isToday={isToday} bare={empty} />}
      {docked ? (
        <div className="fd-cols">
          <div className="fd-left">
            <Top date={day.date} isToday={isToday} bare={empty} />
            {left}
          </div>
          <aside className="fd-dock" aria-label={f("food.add")}>
            <AddPanel date={day.date} isToday={isToday} planned={unloggedPlanned} docked savedMeals={saved} mealSavedN={mealSavedN} pageUndo={notice?.undo ? notice.undo.ids.join(",") : null} onChanged={() => {
              setNotice(null); // an add in the panel is a newer result line: the page's undo goes (one result line per page)
              quickOpen.current = false;
              void rereadSaved();
            }} onCancel={() => undefined} quick={quick} onQuickLeft={() => {
              quickOpen.current = false; // another way to add was picked: the new day no longer waits for this form
              readDue();
            }} />
          </aside>
        </div>
      ) : (
        <div className="fd-left">{left}</div>
      )}
    </main>
  );
}

export function FoodView() {
  const param = useSearchParams().get("date");
  const today = useDayChange(); // draws "today" again after midnight
  const { date, pageKey, keep } = useShownDay(param, today, "/food");
  return <FoodDayPage key={pageKey} date={date} keepDay={keep} />;
}
