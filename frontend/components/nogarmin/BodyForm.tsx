"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { Field } from "@/components/food/FoodBits";
import { useF } from "@/components/food/useF";
import { Track } from "@/components/ui/Track";
import {
  ApiError,
  deleteFoodBody,
  getFoodBody,
  getGarminMode,
  getWeight,
  putFoodBody,
  putManualWeight,
  type BodyActivity,
  type BodyData,
  type BodySex,
  type Weight,
} from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { bodyErrorWord, bodyInput, bodyProblems, isGarminConnected, parseDecimal, weightErrorWord, weightValid, type BodyDraft, type BodyField } from "@/lib/nogarmin";
import { useNog } from "./useNog";
import "@/components/food/food.css";
import "./nogarmin.css";

const SEXES: BodySex[] = ["MALE", "FEMALE", "UNSAID"];
const ACTIVITIES: BodyActivity[] = ["SITTING", "STANDING", "HEAVY"];
/** The target page's one-time line after the form: `?body=removed` (D92) or `?body=connected` (E30: the weight met a Garmin). */
export const REMOVED_PARAM = "body";
export const REMOVED_VALUE = "removed";
export const CONNECTED_VALUE = "connected";
type Done = "saved" | typeof REMOVED_VALUE | typeof CONNECTED_VALUE;
/** The element that takes focus for a field with a problem (the activity group is the focusable wrapper). */
const FIELD_IDS: Record<BodyField, string> = { heightCm: "ng-heightCm", birthYear: "ng-birthYear", activity: "ng-activity-q", weight: "ng-weight" };

type Load = { kind: "loading" } | { kind: "error" } | { kind: "ready"; body: BodyData | null; weight: Weight | null };

/**
 * "Je startdoel" (D92, ADR 0033 section 5.4): a pushed page under /food. Lede, height, year of birth (a year only, never a
 * date picker), the sex track (nothing chosen; unanswered it saves UNSAID, which is what the help line promises, E15),
 * the activity track (one option per row), a weight field only while entering is open and no weigh-in is 30 days old
 * (written through the manual-weight endpoint before the body PUT), the privacy line and Annuleren | Opslaan. An existing
 * row ends with a set-apart "Gegevens verwijderen" (inline confirm).
 */
export function BodyForm() {
  const { n, w, o, x, t } = useNog();
  const { f } = useF();
  const router = useRouter();
  const [load, setLoad] = useState<Load>({ kind: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let live = true;
    Promise.all([getFoodBody(), getWeight().catch(() => null)]).then(
      ([b, weight]) => live && setLoad({ kind: "ready", body: b.body, weight }),
      () => live && setLoad({ kind: "error" }),
    );
    return () => {
      live = false;
    };
  }, [attempt]);

  const back = (
    <Link className="ui-back fd-back" href="/food/target">
      <span aria-hidden="true">‹&nbsp;</span>
      {f("target.title")}
    </Link>
  );
  if (load.kind === "loading") {
    return (
      <main className="ft-page ng-page" data-state="loading" aria-busy="true">
        <p role="status" className="ui-sr">
          {t.status.loading}
        </p>
        {back}
        <div className="ui-skel ng-skel" />
      </main>
    );
  }
  if (load.kind === "error") {
    return (
      <main className="ft-page ng-page" data-state="error">
        {back}
        <p className="fd-problem" role="alert">
          {f("target.loadError")}
        </p>
        <button type="button" className="wk-primary fd-retry" onClick={() => { setLoad({ kind: "loading" }); setAttempt((a) => a + 1); }}>
          {f("food.retry")}
        </button>
      </main>
    );
  }
  return <Form body={load.body} weight={load.weight} back={back} onWeight={(wt) => setLoad({ ...load, weight: wt })} done={(how) => router.push(how === "saved" ? "/food/target" : `/food/target?${REMOVED_PARAM}=${how}`)} words={{ n, w, o, x }} />;
}

type Words = { n: ReturnType<typeof useNog>["n"]; w: ReturnType<typeof useNog>["w"]; o: ReturnType<typeof useNog>["o"]; x: ReturnType<typeof useNog>["x"] };

function Form({ body, weight, back, onWeight, done, words }: { body: BodyData | null; weight: Weight | null; back: React.ReactNode; onWeight: (w: Weight | null) => void; done: (how: Done) => void; words: Words }) {
  const { n, w, o, x } = words;
  const [today] = useState(() => localToday());
  // E30 (O3 fix B2): the weight met a connected Garmin; the line stays while the person is on this page
  const [connected, setConnected] = useState(false);
  const [draft, setDraft] = useState<Omit<BodyDraft, "withWeight">>(() => ({
    height: body ? String(body.heightCm) : "",
    birthYear: body ? String(body.birthYear) : "",
    sex: body ? body.sex : null,
    activity: body ? body.activity : null,
    weight: "",
  }));
  const [errors, setErrors] = useState<Partial<Record<BodyField, string>>>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const set = <K extends keyof typeof draft>(k: K, v: (typeof draft)[K]) => setDraft((cur) => ({ ...cur, [k]: v }));

  // D92: the weight field only when entering is open and the latest weigh-in is not within the last 30 days (never prefilled)
  const withWeight = weight?.canEnter === true && (weight.latestDate === null || weight.latestDate < addDays(today, -30));
  const full: BodyDraft = { ...draft, withWeight };

  const focusFirst = (bad: Partial<Record<BodyField, string>>) => {
    const first = (["heightCm", "birthYear", "activity", "weight"] as BodyField[]).find((k) => bad[k]);
    if (first) document.getElementById(FIELD_IDS[first])?.focus();
  };

  async function save() {
    setGeneral(null);
    const problems = bodyProblems(full, Number(today.slice(0, 4))); // the local calendar year (O3 fix W10), as the app
    if (Object.keys(problems).length > 0) {
      const bad: Partial<Record<BodyField, string>> = {};
      if (problems.heightCm) bad.heightCm = n("nog.body.error.height");
      if (problems.birthYear) bad.birthYear = problems.birthYear === "under18" ? n("nog.body.error.BODY_UNDER_18") : n("nog.body.error.birthYear");
      if (problems.activity) bad.activity = n("nog.body.error.activity");
      if (problems.weight) bad.weight = n("nog.weight.error.kg");
      setErrors(bad);
      focusFirst(bad);
      return;
    }
    setErrors({});
    setBusy(true);
    try {
      // the weight goes through the manual-weight endpoint first: Eten works with Gewicht off
      const kg = withWeight ? parseDecimal(draft.weight) : null;
      let met = false;
      if (withWeight && weightValid(kg)) {
        try {
          await putManualWeight(today, Math.round(kg * 10) / 10);
        } catch (e) {
          if (isGarminConnected(e)) {
            // E30 / O3 fix W4 (as the app, ManualStores.kt:505-514): say so, re-read the mode and the weight (the field
            // gives way), and still save the body data: it does not depend on where the weight comes from
            met = true;
            setConnected(true);
            void getGarminMode();
            onWeight(await getWeight().catch(() => null));
          } else {
            const word = e instanceof ApiError ? weightErrorWord(n, e.field) : null;
            if (word) {
              const bad = { weight: word };
              setErrors(bad);
              focusFirst(bad);
              return;
            }
            throw e;
          }
        }
      }
      await putFoodBody(bodyInput(full));
      done(met ? CONNECTED_VALUE : "saved");
    } catch (e) {
      const mapped = e instanceof ApiError && e.status === 400 ? bodyErrorWord(n, e.code, e.field) : null;
      if (mapped) {
        const bad = { [mapped.field]: mapped.word };
        setErrors(bad);
        focusFirst(bad);
      } else setGeneral(w("action.notSaved"));
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    setBusy(true);
    setGeneral(null);
    try {
      await deleteFoodBody();
      done(REMOVED_VALUE);
    } catch {
      setGeneral(w("action.notSaved"));
      setConfirming(false);
    } finally {
      setBusy(false);
    }
  }

  const invalid = (k: BodyField) => ({ "aria-invalid": errors[k] ? (true as const) : undefined, "aria-describedby": errors[k] ? `ng-${k}-err` : undefined });
  return (
    <main className="ft-page ng-page" data-state="ready">
      {back}
      <form
        className="ng-form ng-body"
        aria-labelledby="ng-body-h"
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          void save();
        }}
      >
        <h1 id="ng-body-h" className="ft-lede ng-lede">
          {n("nog.body.title")}
        </h1>
        <p className="ng-lede-text">{n("nog.body.lede")}</p>
        <Field id="ng-heightCm" label={n("nog.body.height")} error={errors.heightCm ?? null}>
          <input id="ng-heightCm" inputMode="numeric" autoComplete="off" value={draft.height} {...invalid("heightCm")} onChange={(e) => set("height", e.target.value)} />
        </Field>
        <Field id="ng-birthYear" label={n("nog.body.birthYear")} error={errors.birthYear ?? null}>
          <input id="ng-birthYear" inputMode="numeric" autoComplete="off" maxLength={4} value={draft.birthYear} {...invalid("birthYear")} onChange={(e) => set("birthYear", e.target.value)} />
        </Field>
        <div className="ng-q">
          <p className="ng-qh" id="ng-sex-h">
            {n("nog.body.sex")}
          </p>
          <Track label={n("nog.body.sex")} options={SEXES.map((s) => ({ value: s, label: n(`nog.body.sex.${s}`) }))} value={draft.sex} onSelect={(v) => set("sex", v)} />
          <p className="ng-help">{n("nog.body.sexHelp")}</p>
        </div>
        <div className="ng-q" id="ng-activity-q" tabIndex={-1} aria-describedby={errors.activity ? "ng-activity-err" : undefined}>
          <p className="ng-qh" id="ng-activity-h">
            {n("nog.body.activity")}
          </p>
          <Track className="ng-track-stack" label={n("nog.body.activity")} options={ACTIVITIES.map((a) => ({ value: a, label: n(`nog.body.activity.${a}`) }))} value={draft.activity} onSelect={(v) => set("activity", v)} />
          {errors.activity && (
            <p className="fa-err" id="ng-activity-err">
              {errors.activity}
            </p>
          )}
        </div>
        {withWeight && (
          <Field id="ng-weight" label={n("nog.weight.kg")} error={errors.weight ?? null}>
            <input id="ng-weight" inputMode="decimal" autoComplete="off" value={draft.weight} {...invalid("weight")} onChange={(e) => set("weight", e.target.value)} />
          </Field>
        )}
        <p className="ng-help">{n("nog.body.private")}</p>
        {connected && (
          <p className="fa-err" role="alert">
            {o("fn.error.GARMIN_CONNECTED")}
          </p>
        )}
        {general && (
          <p className="fa-err" role="alert">
            {general}
          </p>
        )}
        {/* D92 (O3 fix W9): Plain Annuleren left, Primary right, as the workout sheet */}
        <div className="ng-commit">
          <Link className="wk-textbtn ng-cancel" href="/food/target">
            {x.cancel}
          </Link>
          <button type="submit" className="wk-primary" disabled={busy}>
            {n("nog.body.save")}
          </button>
        </div>
        {body && (
          <div className="fd-delete">
            {confirming ? (
              <div role="group" className="fd-deletewell" aria-label={n("nog.body.remove")}>
                <div className="fa-commit">
                  <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirming(false)} autoFocus>
                    {x.cancel}
                  </button>
                  <button type="button" className="wk-outline" disabled={busy} onClick={() => void remove()}>
                    {n("nog.body.remove")}
                  </button>
                </div>
              </div>
            ) : (
              <button type="button" className="wk-textbtn wk-del fd-deleteverb" disabled={busy} onClick={() => setConfirming(true)}>
                {n("nog.body.remove")}
              </button>
            )}
          </div>
        )}
      </form>
    </main>
  );
}
