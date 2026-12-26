"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useState, type ReactNode } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { useQuiet } from "@/components/week/useQuiet";
import { useWidth } from "@/components/week/useWidth";
import { getCoachProfile, getTargetHistory, getWeight, type FoodDay, type FoodTarget, type TargetHistoryDay, type WeightDirection } from "@/lib/api";
import { DASH } from "@/lib/format";
import { loadError } from "@/lib/errors";
import { chartDays, completeDays28, directionOf, directionValue, floorExtra, gramsN, kcalN, knownSource, nb, num, paceText } from "@/lib/food";
import { BODY_HREF } from "@/lib/nogarmin";
import { CONNECTED_VALUE, REMOVED_PARAM, REMOVED_VALUE } from "@/components/nogarmin/BodyForm";
import "@/components/nogarmin/nogarmin.css";
import { useNog, useNoGarmin } from "@/components/nogarmin/useNog";
import { useW } from "@/components/week/useW";
import { HistoryChart } from "./HistoryChart";
import { Nums } from "./FoodBits";
import { DOCK_MIN } from "./FoodView";
import { useF } from "./useF";
import { useFoodDay } from "./useFoodDay";
import "@/components/week/week.css";
import "./food.css";

type F = ReturnType<typeof useF>["f"];

const kcal = (f: F, n: number) => nb(f("food.kcal", { n: kcalN(n) }));
const plus = (f: F, n: number) => nb(n === 0 ? f("food.kcal", { n: 0 }) : f("target.plus", { n: kcalN(n) }));
const minus = (f: F, n: number) => nb(n === 0 ? f("food.kcal", { n: 0 }) : f("target.minus", { n: kcalN(n) }));

function Row({ label, value, note, notes, sum }: { label: string; value: string; note?: string; notes?: string[]; sum?: boolean }) {
  return (
    <li className={sum ? "ft-row ft-sum" : "ft-row"}>
      <span className="ft-label">{label}</span>
      <span className="ft-value num">{value}</span>
      {note && <span className="ft-note">{note}</span>}
      {notes?.map((n) => (
        <span key={n} className="ft-note">
          {n}
        </span>
      ))}
    </li>
  );
}

/** D76: the carb row after Eiwit. ON with carbs: grams + the g-per-kilo note (+ the capped note); ON without: an empty value, the note says why. */
function CarbRow({ target, f }: { target: FoodTarget; f: F }) {
  if (target.carbGuide !== "ON") return null;
  const c = target.carbs ?? null;
  if (c === null) {
    if (target.carbsNone === undefined || target.carbsNone === null) return null;
    return <Row label={f("target.carbs")} value="" note={f(target.carbsNone === "NO_WEIGHT" ? "target.carbsNoWeight" : "target.carbsNoRoom")} />;
  }
  const notes = [f(c.refKg === "GOAL" ? "target.carbsNote.goal" : "target.carbsNote.weight", { n: num(c.gPerKg, 1), day: f(`target.day.${c.dayClass}`) })];
  if (c.capped) notes.push(f("target.carbsCapped", { g: gramsN(c.guideG) }));
  return <Row label={f("target.carbs")} value={nb(f("food.grams", { n: gramsN(c.g) }))} notes={notes} />;
}

/**
 * F23 (D77 section 3): what the energy row shows. The direction comes from the target (a past day shows what it was computed
 * with); an older server sends none: a deficit meant LOSE, else HOLD. Goal reached = LOSE or GAIN with neither deficit nor surplus.
 */
function ledgerState(target: FoodTarget): { direction: WeightDirection | null; reached: boolean } {
  const direction = target.direction !== undefined ? target.direction : target.deficitKcal > 0 ? "LOSE" : "HOLD";
  const reached = (direction === "LOSE" || direction === "GAIN") && target.deficitKcal === 0 && (target.surplusKcal ?? 0) === 0;
  return { direction, reached };
}

/** The arithmetic as one ruled panel (food.md 8.1): expenditure, deficit, training, [floor], rule, target, protein. */
function Ledger({ target, goalKnown, profilePace }: { target: FoodTarget; goalKnown: boolean; profilePace: number }) {
  const { f } = useF();
  const { direction, reached } = ledgerState(target);
  const surplus = target.surplusKcal ?? 0;
  const pace = paceText(target.paceKgPerWeek ?? profilePace); // an older server sends no pace: the profile's is what it computed with
  const label = reached
    ? f("target.goalReached")
    : direction === "LOSE"
      ? f("target.deficit", { kg: pace })
      : direction === "GAIN"
        ? f("target.surplus", { kg: pace })
        : f("target.deficit.hold");
  const value = direction === "GAIN" && !reached ? plus(f, surplus) : minus(f, target.deficitKcal);
  const note =
    direction === null
      ? f("target.direction.unset")
      : target.paceCap === "WEIGHT"
        ? nb(f("target.paceCap.WEIGHT", { pct: num(direction === "GAIN" ? 0.5 : 1, 1) }))
        : target.paceCap === "KCAL"
          ? nb(f("target.paceCap.KCAL", { kcal: num(direction === "GAIN" ? 500 : 1000) }))
          : undefined;
  return (
    <ul className="ft-ledger" aria-label={f("target.sum")}>
      <Row label={f("target.expenditure")} value={kcal(f, target.expenditureKcal)} note={f(`target.expenditure.${target.source}`)} />
      <Row label={label} value={value} note={note} />
      <Row
        label={f("target.training")}
        value={plus(f, target.trainingAdjustKcal)}
        note={(target.trainingMinutes ?? 0) > 0 ? f("target.training.minutes", { n: target.trainingMinutes }) : target.trainingAdjustKcal > 0 ? f("target.training.note") : f("target.training.none")}
      />
      {(target.longSpreadKcal ?? 0) > 0 && <Row label={f("target.spread")} value={minus(f, target.longSpreadKcal ?? 0)} note={f("target.spread.note")} />}
      {target.floorApplied && <Row label={f("target.floor")} value={plus(f, floorExtra(target))} note={f("target.floorRowNote")} />}
      <Row sum label={f("target.sum")} value={kcal(f, target.kcal)} note={f("target.rounded")} />
      <Row label={f("target.protein")} value={target.proteinG === null ? DASH : nb(f("food.grams", { n: gramsN(target.proteinG) }))} note={goalKnown ? f("target.proteinNote.goal") : f("target.proteinNote.weight")} />
      <CarbRow target={target} f={f} />
    </ul>
  );
}

/** The how-line under the lede: LOSE has its own, GAIN its own; HOLD, not chosen and a reached goal add nothing to the burn. */
function howKey(target: FoodTarget): "target.how" | "target.how.GAIN" | "target.how.HOLD" {
  const { direction, reached } = ledgerState(target);
  return reached || direction === null ? "target.how.HOLD" : direction === "LOSE" ? "target.how" : direction === "GAIN" ? "target.how.GAIN" : "target.how.HOLD";
}

type FloorKey = "target.floorNote" | "target.floorNote.BODY" | "target.floorNote.NONE";

/**
 * E35 / E48 (O3 fix 2 C6): the floor line names what set the floor. A server without `floorBasis` keeps `target.floorNote`
 * (E35); `null` is a stored day (the server never guesses which floor applied): `target.floorNote` with a connected Garmin,
 * no floor line without one, nothing while the mode is unknown (C9).
 */
function floorKey(target: Pick<FoodTarget, "floorBasis">, noGarmin: boolean | null): FloorKey | null {
  const basis = target.floorBasis;
  if (basis === "BODY") return "target.floorNote.BODY";
  if (basis === "NONE") return "target.floorNote.NONE";
  if (basis === null) return noGarmin === false ? "target.floorNote" : null;
  return "target.floorNote";
}

function Loading() {
  const { f, t } = useF();
  return (
    <main className="ft-page" data-state="loading" aria-busy="true">
      <p role="status" className="ui-sr">
        {t.status.loading}
      </p>
      <p className="ft-eyebrow">{f("target.title")}</p>
      <div className="ui-skel ft-skel-lede" />
      {Array.from({ length: 5 }, (_, i) => (
        <div key={i} className="ui-skel ft-skel-row" />
      ))}
      <div className="ui-skel ft-skel-chart" />
      <div className="ui-skel ft-skel-weight" />
    </main>
  );
}

/** ADR 0033 section 5.4 / D92 / E29: one navigating row to the body form (`nog.body.door` without body data, `fn.bodyData` to edit it). */
function BodyDoor({ label }: { label: string }) {
  return (
    <Link className="ft-door" href={BODY_HREF}>
      <span>{label}</span>
      <span className="ft-doorvalue">
        <Chevron />
      </span>
    </Link>
  );
}

function Page({ day }: { day: FoodDay }) {
  const { f } = useF();
  const { w } = useW();
  const { n: nog, o } = useNog();
  // The body form lands here after a delete (D92) or after its weight met a connected Garmin (E30): the line shows once
  // and the parameter is stripped, so a reload or a shared link does not say it again (O3 fix W10).
  const param = useSearchParams()?.get(REMOVED_PARAM) ?? null;
  const [landed] = useState(() => (param === REMOVED_VALUE || param === CONNECTED_VALUE ? param : null));
  useEffect(() => {
    if (landed === null) return;
    const url = new URL(window.location.href);
    url.searchParams.delete(REMOVED_PARAM);
    window.history.replaceState(window.history.state, "", `${url.pathname}${url.search}${url.hash}`);
  }, [landed]);
  const [rootRef, width] = useWidth();
  const history = useQuiet("food-target-history", useCallback(() => getTargetHistory(8), []));
  const profile = useQuiet("food-target-profile", getCoachProfile);
  const weight = useQuiet("food-target-weight", getWeight);
  // section 9: canEnter is true exactly when the mode is not CONNECTED (/api/functions only when the weight read failed);
  // null while unknown: the lines and the chart key that depend on it hold (O3 fix 2 C9)
  const noGarmin = useNoGarmin(weight);
  // an unknown source (a newer server) reads as NONE: a missing word is never shown
  const target = knownSource(day.target) ? day.target : null;
  const needs = target === null ? (day.targetNeeds ?? null) : null;
  const wide = width >= DOCK_MIN;
  const prof = profile.state === "ready" ? profile.data : null;
  const goalKnown = (profile.state === "ready" && profile.data.weightGoalKg !== null) || (weight.state === "ready" && weight.data.goalKg !== null);
  const days: TargetHistoryDay[] | null = history.state === "ready" ? history.data.days : null;
  const n = days ? completeDays28(days) : null;
  const source = knownSource(target);

  const lede = (
    <>
      <p className="ft-eyebrow">{f("target.title")}</p>
      <h1 className="ft-lede">
        {target ? (
          <>
            <span className="ft-head">
              <Nums text={nb(f("target.lede", { kcal: kcalN(target.kcal) }))} />
            </span>{" "}
            <span className="ft-tail">{f("target.ledeTail")}</span>
          </>
        ) : (
          <span className="ft-head">{f("target.ledeNone")}</span>
        )}
      </h1>
      {target ? (
        <p className="ft-how">{f(howKey(target))}</p>
      ) : needs === "BODY" ? (
        <p className="ft-how">{nog("nog.target.none")}</p>
      ) : needs === "WEIGHT" ? (
        <p className="ft-how">{nog("nog.body.needsWeight")}</p>
      ) : (
        <p className="ft-how">{f("target.noneBody")}</p>
      )}
      {needs !== null && <BodyDoor label={nog("nog.body.door")} />}
      {landed === REMOVED_VALUE && (
        <p className="ui-sub" role="status">
          {nog("nog.body.removed")}
        </p>
      )}
      {landed === CONNECTED_VALUE && (
        <p className="ng-result ng-alert" role="alert">
          {o("fn.error.GARMIN_CONNECTED")}
        </p>
      )}
    </>
  );

  const chart: ReactNode =
    history.state === "loading" || noGarmin === null ? (
      <div className="ui-skel ft-skel-chart" data-state="loading" />
    ) : history.state === "failed" || days === null ? (
      <p className="ft-problem" role="alert">
        {f("target.historyError")}
      </p>
    ) : (
      <HistoryChart days={chartDays(days, day.date)} noGarmin={noGarmin === true} />
    );

  const gripState = target?.weightGrip?.state ?? "OK";
  /** F24.8: grip is not OK (an unknown state counts as nothing to say). */
  const noGrip = gripState === "SPARSE" || gripState === "NOISY";
  const kept = source === "ADAPTIVE" && noGrip;
  const learn = (
    <section className="ft-learn" aria-labelledby="ft-learn-h">
      <h2 id="ft-learn-h" className="ft-sechead">
        {f("target.learn")}
      </h2>
      {source === "ADAPTIVE" ? (
        kept ? <p>{f("target.learn.KEPT")}</p> : n !== null && <p>{f("target.learn.ADAPTIVE", { n })}</p>
      ) : source === "BODY" ? (
        n !== null && <p>{f("target.learn.BODY", { n })}</p>
      ) : (
        n !== null && <p>{f("target.learn.GARMIN", { n })}</p>
      )}
      <p>{f("target.learn.complete")}</p>
      {/* E35 (O3 fix B3): without a connected Garmin the weight is entered under Gewicht, whatever the source; held while
          the mode is unknown (C9) */}
      {noGrip && noGarmin !== null && <p>{f(noGarmin ? "target.learn.weight.manual" : "target.learn.weight")}</p>}
      {gripState === "SPARSE" && <p className="ft-grip">{f(target?.weightGrip?.reason === "SHORT" ? "target.grip.SPARSE.SHORT" : "target.grip.SPARSE")}</p>}
      {gripState === "NOISY" && <p className="ft-grip">{f("target.grip.NOISY")}</p>}
      {target && floorKey(target, noGarmin) && <p>{f(floorKey(target, noGarmin) as FloorKey)}</p>}
    </section>
  );

  const door = (
    <Link className="ft-door" href="/settings/coach?edit=pace">
      <span>{f("target.paceLink")}</span>
      <span className="ft-doorvalue">
        {prof === null ? "" : directionValue(f, directionOf(prof), prof.weightPaceKgPerWeek)}
        <Chevron />
      </span>
    </Link>
  );

  const offer = target?.carbGuide === "OFFER" && (
    <Link className="ft-door" href="/settings/coach?edit=carbs">
      <span className="ft-doortext">
        <span>{f("profile.carbGuide")}</span>
        <span className="ft-doorsub">{f("target.carbsOffer")}</span>
      </span>
      <span className="ft-doorvalue">
        {w("coach.off")}
        <Chevron />
      </span>
    </Link>
  );

  const left = (
    <>
      {lede}
      {target && <Ledger target={target} goalKnown={goalKnown} profilePace={prof?.weightPaceKgPerWeek ?? 0} />}
      {/* E29 (O3 fix B1): the door to edit existing body data; `nog.body.title` is only the form's own title */}
      {source === "BODY" && <BodyDoor label={o("fn.bodyData")} />}
      {target && (target.deficitKcal > 0 || (target.surplusKcal ?? 0) > 0) && (
        <p className="ft-medical" data-testid="target-medical">
          {f(target.deficitKcal > 0 ? "target.medical" : "target.medical.GAIN")}
        </p>
      )}
      {/* "Bespreek deze hoeveelheden": the doctor line stands only where an amount is shown (app parity, D76). */}
      {target?.carbGuide === "ON" && target.carbs != null && (
        <p className="ft-medical" data-testid="carbs-medical">
          {f("carbs.medical")}
        </p>
      )}
      <section className="ft-history" aria-labelledby="ft-history-h">
        <h2 id="ft-history-h" className="ft-sechead">
          {f("target.history")}
        </h2>
        {chart}
      </section>
    </>
  );
  const right = (
    <>
      {learn}
      {door}
      {offer}
      <p className="ft-disclaimer">{f("target.disclaimer")}</p>
    </>
  );

  return (
    <main className="ft-page" data-state="ready" data-wide={wide || undefined} ref={rootRef}>
      <Link className="ui-back fd-back" href="/food">
        <span aria-hidden="true">‹&nbsp;</span>
        {f("food.title")}
      </Link>
      {wide ? (
        <div className="fd-cols ft-cols">
          <div className="fd-left">{left}</div>
          <div className="ft-right">{right}</div>
        </div>
      ) : (
        <>
          {left}
          {right}
        </>
      )}
    </main>
  );
}

/** Dagdoel (food.md 8): always today's target; the arithmetic, the safety rule in words, the 8-week history. */
export function TargetView() {
  const { f } = useF();
  const { state, retry } = useFoodDay(null);
  if (state.kind === "loading") return <Loading />;
  if (state.kind === "error") {
    return (
      <main className="ft-page" data-state="error">
        <Link className="ui-back fd-back" href="/food">
          <span aria-hidden="true">‹&nbsp;</span>
          {f("food.title")}
        </Link>
        <p className="ft-eyebrow">{f("target.title")}</p>
        <p className="fd-problem" role="alert">
          {loadError(state.error, f("target.loadError"))}
        </p>
        <button type="button" className="wk-primary fd-retry" onClick={retry}>
          {f("food.retry")}
        </button>
      </main>
    );
  }
  return <Page day={state.day} />;
}
