"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useState } from "react";
import { getManualWorkouts, getWorkouts, type ManualWorkout, type WorkoutList as WorkoutListData, type WorkoutSummary } from "@/lib/api";
import { useQuiet } from "@/components/week/useQuiet";
import { loadError } from "@/lib/errors";
import { formatHoursMinutes, formatNumber } from "@/lib/format";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { heavierAdvice, STRENGTH_HREF } from "@/lib/strength";
import { useStrengthOverview } from "@/components/strength/useStrengthOverview";
import { MetricMark } from "@/components/v2/Marks";
import { useKeyedRead } from "@/components/useKeyedRead";
import { chipLabel, formatDistanceKm, formatTypeKey, formatWhen, rowPace, workoutTitle } from "@/lib/workouts";
import { ManualWorkouts } from "@/components/nogarmin/ManualWorkouts";
import { useGarminMode, useNog } from "@/components/nogarmin/useNog";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import { ChipCheck, FilterChips } from "@/components/ui/FilterChips";
import "./workout-list.css";

// `types` is the filter list of the first page; "Show older" keeps it as it was.
type Loaded = { ok: true; items: WorkoutSummary[]; nextBefore: string | null; types: WorkoutListData["types"] };

/** One page of the list: the cap of system.md 4.6 ("Show 20 older"). */
const PAGE = 20;
/** Filter buttons before the native "More" (system.md section 5: 4 fit at 360). */
const BUTTONS = 3; // All + 3 type chips + "More" = 4 chips and a select

const NB = " ";

/**
 * "Wed 18 Nov, 19:05" + 0:43 -> "Wed 18 Nov · 0:43" (D84: the duration the app row has; the start time is on the detail page,
 * as in the app's rowMeta). The dot stays with the part before it and each part is one unbreakable run, so a wrapped line
 * never starts with "·" or splits "18 Nov".
 */
const whenLine = (startTimeLocal: string | null, durationSeconds: number | null) => {
  const parts = [formatWhen(startTimeLocal).split(", ")[0], ...(durationSeconds == null ? [] : [formatHoursMinutes(durationSeconds)])];
  return parts.map((p) => p.replaceAll(" ", NB)).join(`${NB}· `);
};

/** /workouts: newest first, a type filter from `types`, 20 rows at a time ("Show 20 older", fetching by `nextBefore`). */
export function WorkoutList() {
  const { workouts: t, strength } = useT();
  // The Kracht door previews what is open (as in the app); while unknown it says what the page is for.
  const kracht = useStrengthOverview();
  const krachtSub =
    kracht === null || (kracht.advice.length === 0 && kracht.exercises.length === 0)
      ? strength.doorSub
      : heavierAdvice(kracht.advice).length > 0 // R24 (#56): what the Vandaag door and the Kracht page count, not the holds
        ? strength.doorOpen(heavierAdvice(kracht.advice).length)
        : strength.doorNone;
  // ADR 0033 5.5: the group "Zelf ingevoerd" (above the Garmin rows without a Garmin, below them otherwise)
  const { mode, reread } = useGarminMode();
  const { n, o } = useNog();
  const manualRead = useQuiet("manual-workouts", getManualWorkouts);
  const [ownFresh, setOwnFresh] = useState<ManualWorkout[] | null>(null);
  // E30 (O3 fix B2): a 409 from the sheet says so over the lists and stays while the person is on the page
  const [connected, setConnected] = useState(false);
  const own = ownFresh ?? (manualRead.state === "ready" ? manualRead.data.workouts : null);
  const ownFirst = mode !== null && mode !== "CONNECTED";
  // #204: the filter lives in the address (`?type=`), so Back and a reload keep it; `picked.url` notices an address that changed under us
  const urlType = useSearchParams()?.get("type") ?? "";
  const [picked, setPicked] = useState({ url: urlType, type: urlType });
  if (picked.url !== urlType) setPicked({ url: urlType, type: urlType });
  const type = picked.type;
  const [types, setTypes] = useState<WorkoutListData["types"]>([]);
  // These belong to the request key they were started for; a filter change makes them stale, so they read as unset.
  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [failedKey, setFailedKey] = useState<string | null>(null);
  const [shownFor, setShownFor] = useState<{ key: string; n: number } | null>(null);
  // Every filter change and retry bumps the attempt, so a key is never reused (A -> B -> A is a new request).
  const { key, outcome, retry, setSettled } = useKeyedRead<Loaded>(
    type,
    () =>
      getWorkouts({ type: type || undefined }).then((page) => ({
        ok: true,
        items: page.workouts,
        nextBefore: page.nextBefore,
        types: page.types,
      })),
    (loaded) => {
      setTypes(loaded.types);
      // an address with a type nobody has (`types` lists every one) reads as "all"
      if (type !== "" && type === urlType && !loaded.types.some((x) => x.typeKey === type)) changeType("");
    },
  );
  function changeType(next: string) {
    setPicked({ url: urlType, type: next });
    retry();
    const url = new URL(window.location.href);
    if (next) url.searchParams.set("type", next);
    else url.searchParams.delete("type");
    window.history.replaceState(null, "", url.pathname + url.search); // no navigation, so no jump to the top
  }
  const busy = busyKey === key;
  const moreFailed = failedKey === key;
  const shown = shownFor?.key === key ? shownFor.n : PAGE;

  async function fetchOlder() {
    if (!outcome?.ok || outcome.nextBefore === null || busy) return;
    const forKey = key;
    setBusyKey(forKey);
    setFailedKey(null);
    try {
      const page = await getWorkouts({ type: type || undefined, before: outcome.nextBefore });
      setSettled((prev) =>
        prev && prev.key === forKey && prev.outcome.ok
          ? { key: forKey, outcome: { ...prev.outcome, items: [...prev.outcome.items, ...page.workouts], nextBefore: page.nextBefore } }
          : prev,
      );
    } catch {
      setFailedKey(forKey);
    } finally {
      setBusyKey((k) => (k === forKey ? null : k));
    }
  }

  function showOlder() {
    if (!outcome?.ok || busy) return;
    setShownFor({ key, n: shown + PAGE });
    // The next 20 are not all loaded yet: fetch the following page; the rows appear as it lands.
    if (outcome.items.length < shown + PAGE) void fetchOlder();
  }

  const byCount = [...types].sort((a, b) => b.count - a.count);
  const visible = byCount.slice(0, BUTTONS);
  // A type chosen from "More" takes the last button, so the pressed state is always visible.
  if (type !== "" && !visible.some((t) => t.typeKey === type)) {
    const chosen = byCount.find((t) => t.typeKey === type) ?? { typeKey: type, count: 0 };
    visible.splice(BUTTONS - 1, 1, chosen);
  }
  const more = byCount.filter((t) => !visible.some((v) => v.typeKey === t.typeKey));
  // E39: the Garmin list has no rows at all (not filtered, read), so an empty own group may say "Nog geen trainingen"
  const garminNone = outcome !== null && (!outcome.ok || (outcome.items.length === 0 && type === ""));
  const manual = (
    <ManualWorkouts
      items={own}
      mode={mode}
      garminNone={garminNone}
      onItems={setOwnFresh}
      onConnected={() => {
        setConnected(true);
        reread();
      }}
    />
  );

  // O3 fix 2 W6 (R2 S1): until the mode is known only the lede and the manual-group slot are held (a person without a
  // Garmin never sees "je horloge" or the Garmin empty line flash by); the Garmin list renders at once for everyone
  const modeKnown = mode !== null;
  // B12 (D92 :1391): without a connected Garmin the Kracht door only when the overview has advice or exercises (also the
  // rule while the mode is unknown: true in every mode)
  const krachtUsed = kracht !== null && (kracht.advice.length > 0 || kracht.exercises.length > 0);
  const krachtDoor = mode === "CONNECTED" || krachtUsed;

  let body;
  if (outcome === null) {
    body = (
      <p className="ui-sub wl-status" role="status">
        {t.list.loading}
      </p>
    );
  } else if (!outcome.ok) {
    body = (
      <section className="ui-sec wl-status">
        <p className="answerError" role="alert">
          {loadError(outcome.error, t.list.loadError)}
        </p>
        <div className="wl-actions">
          <button type="button" className="ui-btn2" onClick={retry}>
            {t.retry}
          </button>
        </div>
      </section>
    );
  } else if (outcome.items.length === 0) {
    body = type ? (
      <div className="wl-status" data-state="filtered-empty">
        <p>{t.list.noneOfType(formatTypeKey(type))}</p>
        <div className="wl-actions">
          <button type="button" className="ui-btn2" onClick={() => changeType("")}>
            {t.list.showAll}
          </button>
        </div>
      </div>
    ) : ownFirst || !modeKnown ? null : ( // without a Garmin the manual group above speaks (its own empty line; B13: PENDING too)
      <p className="wl-status" data-state="empty">
        {t.list.empty}
      </p>
    );
  } else {
    const rows = outcome.items.slice(0, shown);
    const hasOlder = outcome.items.length > shown || outcome.nextBefore !== null;
    body = (
      <section className="ui-wlist wl" aria-label={t.list.listLabel}>
        <div className="ui-wl-head" aria-hidden="true">
          <span>{t.list.headWorkout}</span>
          <span>{t.list.headDistance}</span>
          <span>{t.list.headAvgBpm}</span>
        </div>
        <ul>
          {rows.map((w) => {
            const pace = rowPace(w);
            return (
            <li key={w.id}>
              <Link href={`/workouts/${w.id}`}>
                <span className="ui-wl-name">
                  <MetricMark metric="load" />
                  <b>{workoutTitle(w)}</b>
                  <span className="ui-sub">{whenLine(w.startTimeLocal, w.durationSeconds)}</span>
                </span>
                <span className="ui-n">
                  {formatDistanceKm(w.distanceMeters)}
                  {w.distanceMeters == null && <span className="ui-sr">{t.list.noDistance}</span>}
                  {pace && (
                    <small className="wl-pace">
                      <span aria-hidden="true">{t.list.pace(pace)}</span>
                      <span className="ui-sr"> {t.list.paceSpoken(pace)}</span>
                    </small>
                  )}
                </span>
                <span className="ui-n">
                  {formatNumber(w.averageHeartRate)}
                  <span className="ui-sr">{t.list.averageBpm}</span>
                </span>
              </Link>
            </li>
            );
          })}
        </ul>
        {moreFailed && (
          <p className="answerError" role="alert">
            {t.list.moreFailed}
          </p>
        )}
        {hasOlder && (
          <button type="button" className="ui-btn2 wl-more" onClick={showOlder} disabled={busy}>
            {busy ? t.loading : t.list.showOlder(PAGE)}
          </button>
        )}
      </section>
    );
  }

  return (
    <>
      {/* The segment names the page (no large "Trainingen"); the deck stays as the app's quiet subtitle. */}
      <VerloopSegments current="workouts" title={t.pageTitle} />
      <main className="ui-main wl-main">
        {/* "Alles wat je horloge opnam": not true without a connected Garmin (section 5.1: never "je horloge"); E31 */}
        {modeKnown ? (
          <p className="ui-sub vs-lede">{ownFirst ? n("nog.workouts.lede") : t.deck}</p>
        ) : (
          // W6: the lede's line is reserved (no jump when it lands), its words wait for the mode
          <p className="ui-sub vs-lede wl-lede-hold" aria-hidden="true">
            {NB}
          </p>
        )}
        {krachtDoor && (
          <Link className="wl-door" href={STRENGTH_HREF}>
            <span>
              <b>{strength.door}</b>
              <small>{krachtSub}</small>
            </span>
            <Chevron />
          </Link>
        )}
        {connected && (
          <p className="ng-result ng-alert" role="alert">
            {o("fn.error.GARMIN_CONNECTED")}
          </p>
        )}
        {(types.length > 0 || type !== "") && (
          <FilterChips label={t.list.filterLabel}>
            <button type="button" aria-pressed={type === ""} onClick={() => changeType("")}>
              {type === "" && <ChipCheck />}
              {t.list.all}
            </button>
            {visible.map((t) => (
              <button key={t.typeKey} type="button" aria-pressed={type === t.typeKey} onClick={() => changeType(t.typeKey)}>
                {type === t.typeKey && <ChipCheck />}
                {chipLabel(t.typeKey)}
              </button>
            ))}
            {more.length > 0 && (
              <select aria-label={t.list.moreTypes} value="" onChange={(e) => e.target.value && changeType(e.target.value)}>
                <option value="">{t.list.more}</option>
                {more.map((t) => (
                  <option key={t.typeKey} value={t.typeKey}>
                    {`${formatTypeKey(t.typeKey)} (${t.count})`}
                  </option>
                ))}
              </select>
            )}
          </FilterChips>
        )}
        {ownFirst && manual}
        {body}
        {mode === "CONNECTED" && manual}
      </main>
    </>
  );
}
