"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Fragment, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { HistoryChart } from "@/components/food/HistoryChart";
import { useF } from "@/components/food/useF";
import { useFoodDay } from "@/components/food/useFoodDay";
import { OwnWeights, WeightForm } from "@/components/nogarmin/ManualWeight";
import { useNog, useNoGarmin } from "@/components/nogarmin/useNog";
import { DomainBand, EmptyFrame } from "@/components/status/DomainBand";
import { Chevron } from "@/components/ui/Chevron";
import { PageHeader } from "@/components/ui/PageHeader";
import { WeightMini } from "@/components/week/WeightRow";
import { useQuiet } from "@/components/week/useQuiet";
import { useV } from "@/components/week/useV";
import { hasWeighDays, weighDaysOf, weighDaysText } from "@/lib/weigh";
import { getCoachProfile, getGarminMode, getWeight, type Weight } from "@/lib/api";
import { BurnedEaten } from "@/components/weight/BurnedEaten";
import { useDayLog } from "@/components/weight/useDayLog";
import { useHistory } from "@/components/weight/useHistory";
import { showsBurned } from "@/lib/burned";
import { ifLeft } from "@/lib/leftFocus";
import "@/components/nogarmin/nogarmin.css";
import { CompositionCharts } from "@/components/weight/CompositionCharts";
import { compositionWords, makeC } from "@/lib/composition";
import { isIsoDate, localToday } from "@/lib/dates";
import { useFunctions } from "@/lib/functions";
import { formatNumber } from "@/lib/format";
import { chartDays, directionOf, directionValue, knownSource } from "@/lib/food";
import { shortDay, weightWords } from "@/lib/planWeek";
import { joinUnit } from "@/lib/planWords";
import { goalDiffersInGarmin } from "@/lib/weightGoal";
import "@/components/week/week.css";
import "@/components/food/food.css";
import "./weight.css";

/** The measured numbers of a sentence in 640 ink (as the Week row). */
function Nums({ text }: { text: string }) {
  const out: ReactNode[] = [];
  let at = 0;
  for (const hit of text.matchAll(/\d+(?:[.,]\d+)?/g)) {
    out.push(text.slice(at, hit.index), <b key={hit.index}>{hit[0]}</b>);
    at = hit.index + hit[0].length;
  }
  out.push(text.slice(at));
  return (
    <>
      {out.map((o, i) => (
        <Fragment key={i}>{o}</Fragment>
      ))}
    </>
  );
}

function Door({ href, label, value }: { href: string; label: string; value: string }) {
  return (
    <Link className="fd-door" href={href}>
      <b>{label}</b>
      <span>{value}</span>
      <Chevron />
    </Link>
  );
}

// from=gewicht: Opslaan there returns here with ?saved=1 (the app leaves `profile.saved` on this page)
const PACE_DOOR = "/settings/coach?edit=pace&from=gewicht";
// D80 section 1: the Weegdagen door, after the pace door; opens the profile form at the picker
const WEIGH_DOOR = "/settings/coach?edit=weighDays&from=gewicht";

/** Gewicht (redesign 8.2): latest weigh-in, trend, to goal, the 90-day chart, goal and pace rows, the 8-week history, the Dagdoel row. */
export function WeightView() {
  const { f, w, t } = useF();
  const { v } = useV();
  const weight = useQuiet("gewicht-weight", getWeight, "profile");
  const profile = useQuiet("gewicht-profile", getCoachProfile, "profile");
  const history = useHistory();
  const headingRef = useRef<HTMLHeadingElement>(null);
  const retryFocus = useRef(false);
  // D98 section 4 (FAILED): a read that lands while Probeer opnieuw has focus moves it to the heading, never to the page top
  useLayoutEffect(() => {
    if (history.state === "ready" && retryFocus.current) {
      retryFocus.current = false;
      headingRef.current?.focus();
    }
  }, [history.state]);
  const food = useFoodDay(null);
  // Shown once: the param leaves the URL after the first render, so a reload does not repeat the notice (as the app).
  const params = useSearchParams();
  const [saved] = useState(params?.get("saved") === "1");
  // F40.3: the door to a day in Eten leaves `?day=` on this entry, so the browser's Back shows that day open again
  const [returnDay] = useState(() => {
    const day = params?.get("day") ?? null;
    return day !== null && isIsoDate(day) ? day : null;
  });
  // only for the params the page came with: the door's own `?day=`, set below, must stay in the history entry
  useEffect(() => {
    if (saved || returnDay !== null) window.history.replaceState(null, "", "/gewicht");
  }, [saved, returnDay]);
  const { flags } = useFunctions();

  const { n, o } = useNog();
  // ADR 0033: a manual entry or delete answers with the new body; it replaces what the quiet read gave
  const [fresh, setFresh] = useState<Weight | null>(null);
  const [connected, setConnected] = useState(false);
  const data: Weight | null = fresh ?? (weight.state === "ready" ? weight.data : null);
  const canEnter = data?.canEnter === true;
  const manualPoints = data?.points.some((p) => p.source === "MANUAL") ?? false;
  const prof = profile.state === "ready" ? profile.data : null;
  const words = data ? weightWords(w, data) : null;
  // D92: "· zelf ingevoerd" when the latest reading is manual (the day's winning reading is the point's `source`)
  const latestManual = data?.points.find((p) => p.date === data.latestDate)?.source === "MANUAL";
  const trend = data && words ? (data.points.length < 3 ? joinUnit(w("weight.noTrend")) : words.trend) : "";

  let top: ReactNode;
  if (weight.state === "loading" && fresh === null) {
    top = (
      <>
        <div className="ui-skel gw-skel-top" data-state="loading" />
        <div className="ui-skel gw-skel-chart" />
      </>
    );
  } else if (data === null) {
    top = (
      <>
        <p className="gw-err" role="alert">
          {w("settings.loadError")}
        </p>
        <button type="button" className="wk-primary fd-retry" onClick={weight.retry}>
          {f("food.retry")}
        </button>
      </>
    );
  } else if (words === null || data.latestKg === null) {
    // V5-2 §15.6: no weigh-in yet: the header band (what is missing), one Primary where a weight can be entered here (it goes to
    // the form's field), and the chart's card as an empty frame
    top = (
      <>
        <DomainBand domain="weight" word={w("weight.title")} lede={canEnter ? n("nog.weight.none") : w("weight.none")} asP bare>
          {canEnter && (
            // the form's "Opslaan" is the page's one Primary; this is the quiet way down to its field
            <button type="button" className="wk-link" onClick={() => document.getElementById("ng-kg")?.focus()}>
              {n("nog.weight.add")}
              <Chevron />
            </button>
          )}
        </DomainBand>
        <EmptyFrame kind="chart" caption={w("weight.noTrend")} />
      </>
    );
  } else {
    // O3 fix W10 (design nit): the kg leads the readout; "gewogen 5 dec · zelf ingevoerd" follows in the quieter size
    const latest = joinUnit(w("weight.latest", { kg: formatNumber(data.latestKg, 1), date: data.latestDate ? shortDay(data.latestDate) : "—" }));
    const kgText = joinUnit(`${formatNumber(data.latestKg, 1)} kg`);
    const lead = latest.startsWith(kgText) ? kgText : "";
    top = (
      <>
        <p className="ui-sr">{words.spoken}</p>
        <p className="gw-latest num" aria-hidden="true">
          {lead && <span className="gw-kg">{lead}</span>}
          <span className={lead ? "gw-when" : undefined}>
            {/* E46 (#189): both dots stay with the word before them, so no line starts with one; "zelf ingevoerd" is one word group (its own no-break space) */}
            {latest.slice(lead.length).replace(/^ ·/, "\xA0·")}
            {latestManual && `\xA0· ${n("nog.weight.manual")}`}
          </span>
        </p>
        <p className="gw-sent" data-testid="trend" aria-hidden="true">
          <Nums text={trend} />
        </p>
        {words.goal && (
          <p className="gw-sent" data-testid="to-goal" aria-hidden="true">
            <Nums text={words.goal} />
          </p>
        )}
        <WeightMini weight={data} wide />
      </>
    );
  }

  const goalKg = data?.goalKg ?? null;
  const goalValue =
    goalKg === null
      ? ""
      : prof?.weightGoalKg != null && prof.weightGoalDate
        ? joinUnit(w("profile.weightGoalLine", { kg: formatNumber(prof.weightGoalKg, 1), date: shortDay(prof.weightGoalDate) }))
        : joinUnit(`${formatNumber(goalKg, 1)} kg`);
  const paceValue = prof ? directionValue(f, directionOf(prof), prof.weightPaceKgPerWeek) : "—";

  const c = useMemo(() => makeC(t), [t]);
  // ADR 0036: only a known direction yields the course sentence; the direction comes from the profile read above
  const comp = data ? compositionWords(c, data, prof ? directionOf(prof) : null) : null;

  // O3 fix 2 C9: the chart key depends on the mode (Garmin's burned calories are not drawn without one): it holds until known
  const modeNoGarmin = useNoGarmin(weight);
  const noGarmin = fresh ? canEnter : modeNoGarmin;
  // D98 section 1: "Gegeten en verbrand" or the existing chart, never both. Mode not known yet: the answer decides.
  // D98 section 8: the saving state of a day's "alles ingevuld" belongs to this visit, so it lives here and not in the section
  const dayLog = useDayLog(history.reread, history.state === "ready" ? history.data : null, noGarmin === true);
  const burned = history.state === "ready" && showsBurned(history.data, noGarmin);
  const nothingKnown = history.state === "loading" && noGarmin !== true;
  let histBody: ReactNode;
  if (history.state === "failed") {
    histBody = (
      <>
        <p className="ft-problem" role="alert">
          {f("target.historyError")}
        </p>
        <button
          type="button"
          className="wk-outline"
          aria-disabled={history.busy || undefined}
          aria-busy={history.busy || undefined}
          onFocus={() => {
            retryFocus.current = true;
          }}
          onBlur={(e) =>
            ifLeft(e.currentTarget, () => {
              retryFocus.current = false;
            })
          }
          onClick={() => !history.busy && history.retry()}
        >
          {f("food.retry")}
        </button>
      </>
    );
  } else if (history.state === "ready" && burned) {
    histBody = (
      <BurnedEaten
        history={history.data}
        toHeading={() => headingRef.current?.focus()}
        log={dayLog}
        foodOn={flags.food}
        returnDay={returnDay}
        onToFood={(date) => window.history.replaceState(null, "", `/gewicht?day=${date}`)}
      />
    );
  } else if (history.state === "ready" && noGarmin !== null) {
    histBody = <HistoryChart days={chartDays(history.data.days, localToday())} noGarmin={noGarmin} />;
  } else {
    histBody = <div className="ui-skel gw-skel-chart" data-state="loading" />;
  }
  const histSection: ReactNode = nothingKnown ? (
    <div className="be-skel" data-state="loading">
      <div className="ui-skel be-skel-lead" />
      <div className="ui-skel be-skel-week" />
    </div>
  ) : (
    <section className="gw-hist" aria-labelledby="gw-hist-h">
      <h2 id="gw-hist-h" className="ft-sechead" tabIndex={-1} ref={headingRef}>
        {burned ? f("burned.title") : f("target.history")}
      </h2>
      {histBody}
    </section>
  );

  const dagdoelValue = food.state.kind !== "ready" ? "—" : f(`food.targetRow.${knownSource(food.state.day.target) ?? "NONE"}`);
  const dagdoel =
    food.state.kind === "error" ? (
      <p className="ft-problem" role="alert">
        {f("target.loadError")}
      </p>
    ) : (
      <Door href="/food/target" label={f("food.targetRow")} value={dagdoelValue} />
    );

  return (
    <>
      <PageHeader title={w("weight.title")} back={{ href: "/", label: t.common.nav.today }} />
      <main className="ui-main gw-main" data-state={weight.state}>
        {top}
        {/* D92: weight.source says the weight comes from Garmin Connect: not drawn while entering is open; after connecting
            nog.weight.fromGarmin takes its place when manual points exist (one line, not two that say the same) */}
        {/* E30 (O3 fix B2): a 409 says so in the form's place and stays while the person is on the page */}
        {connected && (
          <p className="ng-result ng-alert" role="alert">
            {o("fn.error.GARMIN_CONNECTED")}
          </p>
        )}
        {data !== null && !canEnter && (
          <p className="gw-source" data-testid="weight-source">
            {manualPoints ? n("nog.weight.fromGarmin") : w("weight.source")}
          </p>
        )}
        {canEnter && (
          <WeightForm
            onData={setFresh}
            onConnected={() => {
              setConnected(true);
              void getGarminMode();
              void getWeight().then(setFresh, () => undefined);
            }}
          />
        )}
        {data !== null && <OwnWeights points={data.points} onData={setFresh} />}
        {comp && (
          <section className="gw-comp" aria-labelledby="gw-comp-h">
            <h2 id="gw-comp-h" className="ft-sechead">
              {c("composition.head")}
            </h2>
            <p className="ui-sr">{comp.spoken}</p>
            <p className="gw-sent" aria-hidden="true">
              {comp.sentence}
            </p>
            <p className="gw-sent gw-line num" aria-hidden="true">
              {comp.fat}
            </p>
            <p className="gw-sent gw-line num" aria-hidden="true">
              {comp.muscle}
            </p>
            {comp.water !== null && (
              <p className="gw-sent gw-line num" aria-hidden="true">
                {comp.water}
              </p>
            )}
            {data && <CompositionCharts weight={data} c={c} />}
            <p className="gw-source">{comp.foot}</p>
          </section>
        )}
        {saved && (
          <p className="ui-sub" role="status">
            {w("profile.saved")}
          </p>
        )}
        <div className="gw-rows">
          {goalKg !== null && <Door href={PACE_DOOR} label={w("profile.weightGoal")} value={goalValue} />}
          {data && goalDiffersInGarmin(data) && (
            <p className="gw-goalnote" data-testid="goal-garmin-differs">
              {joinUnit(w("profile.weightGoalGarminDiffers", { kg: formatNumber(data.garminGoalKg, 1) }))}
            </p>
          )}
          <Door href={PACE_DOOR} label={f("profile.pace")} value={paceValue} />
          {prof && hasWeighDays(prof) && <Door href={WEIGH_DOOR} label={v("profile.weighDays")} value={weighDaysText(v, f, weighDaysOf(prof))} />}
        </div>
        {histSection}
        <div className="gw-rows">{dagdoel}</div>
      </main>
    </>
  );
}
