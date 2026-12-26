"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Toggle } from "@/components/notify/Toggle";
import { useQuiet } from "@/components/week/useQuiet";
import { useW } from "@/components/week/useW";
import { EnergyEnableSheet } from "@/components/energy/EnergySheet";
import { answerNoGarmin, ApiError, ENERGY_CONSENT_REQUIRED, ENERGY_OFF, getFoodBody, GARMIN_CONNECTED, isDemoRefusal, putFunction, type EnergyRow, type FunctionName, type FunctionRow, type FunctionsView } from "@/lib/api";
import { refreshDisplay, saveDisplay, useDisplay } from "@/lib/display";
import { refreshFunctions, useFunctions } from "@/lib/functions";
import { BODY_HREF } from "@/lib/nogarmin";
import { fill } from "@/lib/planWords";
import { Row } from "./SettingsGroups";
import { SettingsLoadError } from "./SettingsSkeleton";
import "@/components/notify/notify.css";
import "./functions.css";

type OnboardingWords = ReturnType<typeof useT>["onboarding"]["words"];

/** The reason line of a row (ADR 0033 section 3.6, D93): null when the server sends no `why`. */
export function whyLine(o: OnboardingWords, fn: "food" | "weight" | "week", row: FunctionRow): string | null {
  const why = row.why;
  if (!why) return null;
  const n = why.n ?? 0;
  switch (why.code) {
    case "FOOD_DAYS":
      return fill(o["fn.why.FOOD_DAYS"], { n });
    case "WEIGH_INS":
      return n === 1 ? o["fn.why.WEIGH_INS.one"] : fill(o["fn.why.WEIGH_INS"], { n });
    case "FOUND":
      if (fn === "food") return fill(o["fn.why.FOUND.food"], { n });
      return n === 1 ? o["fn.why.FOUND.weight.one"] : fill(o["fn.why.FOUND.weight"], { n });
    case "FOOD_NONE":
      return o["fn.why.FOOD_NONE"];
    case "WEIGHT_NONE":
      return o["fn.why.WEIGHT_NONE"];
    case "WAITING":
      return o["fn.why.WAITING"];
    case "NO_KEY":
      return o["fn.why.NO_KEY"];
  }
}

type Result =
  | { kind: "done"; fn: FunctionName; on: boolean }
  | { kind: "failed"; fn: FunctionName; next: boolean }
  | { kind: "demo"; fn: FunctionName } // ADR 0044 D12: the public demo does not turn functions off for everyone
  | { kind: "garmin-connected" }
  | { kind: "garmin-failed"; demo?: boolean };

/**
 * Instellingen › Functies (ADR 0033 section 3.5, D93): the lede, the three switch rows (name, consequence line, reason line,
 * switch), the coach row, the Garmin block for NONE and PENDING, the notify footnote. A tap saves; the shell re-reads after
 * every write, so a tab goes or comes while this page is open.
 */
export function FunctionsSettings() {
  const { view, status } = useFunctions();
  // B3: a background read that fails (the store goes back to "all on") keeps this page: the last view stays until a new one
  const [kept, setKept] = useState<FunctionsView | null>(null);
  if (view && view !== kept) setKept(view);
  useEffect(() => {
    void refreshFunctions();
  }, []);
  const { w } = useW();
  const shown = view ?? kept;
  if (shown) return <Ready view={shown} />;
  if (status === "failed") return <SettingsLoadError message={w("settings.loadError")} onRetry={() => void refreshFunctions()} />;
  return <FunctionsSkeleton />;
}

/** D93: the lede band, three switch rows at their final height and the coach row (D-W N1). */
function FunctionsSkeleton() {
  const { status } = useT();
  return (
    <div className="fn-page" data-state="loading" aria-busy="true">
      <p role="status" className="ui-sr">
        {status.loading}
      </p>
      <div className="ui-skel fn-skel-lede" />
      <div className="fn-panel">
        <div className="ui-skel fn-skel-row" />
        <div className="ui-skel fn-skel-row" />
        <div className="ui-skel fn-skel-row" />
        <div className="ui-skel fn-skel-coach" />
      </div>
    </div>
  );
}

/** ADR 0034 section 1.2: with Eten and Week on, Energie makes six tabs and Week leaves the phone bar: the line says where it went. */
function energyDone(on: boolean, view: FunctionsView): "fn.done.energy.on" | "fn.done.energy.onSixTabs" | "fn.done.energy.off" {
  if (!on) return "fn.done.energy.off";
  return view.food.on && view.week.on ? "fn.done.energy.onSixTabs" : "fn.done.energy.on";
}

/**
 * The four switch rows with their save, result line and retry (D93): shared by Instellingen › Functies and flow step 2.
 * `door` is the startdoel door under the Eten row (Functies page only). Energie (ADR 0034 section 1.1) differs in two ways:
 * turning it on without the current consent does NOT flip the switch, it opens the consent sheet (`sheet`, which the page
 * renders), and, while it is on, a second switch under it starts the app with Energie (`PUT /api/display`).
 */
export function useFunctionSwitches(view: FunctionsView, door = false) {
  const { onboarding, energy, auth } = useT();
  const o = onboarding.words;
  const e = energy.words;
  const [optimistic, setOptimistic] = useState<Partial<Record<FunctionName, boolean>>>({});
  const [result, setResult] = useState<Result | null>(null);
  const [sheet, setSheet] = useState(false);
  // E58: only the newest save of a switch clears its optimistic value and writes the result line
  const saves = useRef<Partial<Record<FunctionName, number>>>({});
  const taps = useRef(0);
  const panel = useRef<HTMLDivElement>(null);
  const noGarmin = view.garmin !== "CONNECTED";
  // the start row: one optimistic value, newest save wins (the display store itself drops an old answer)
  const display = useDisplay();
  const [startOpt, setStartOpt] = useState<boolean | null>(null);
  const [startFailed, setStartFailed] = useState(false);
  const startSaves = useRef(0);
  useEffect(() => {
    if (view.energy.on) void refreshDisplay();
  }, [view.energy.on]);

  async function save(fn: FunctionName, next: boolean) {
    const mine = (saves.current[fn] = (saves.current[fn] ?? 0) + 1);
    const newest = () => saves.current[fn] === mine;
    // ADR 0048 R26: the result line belongs to the newest tap of ANY switch, so an older save of another switch that
    // answers late never writes its line over the newest tap's
    const tap = ++taps.current;
    const newestTap = () => taps.current === tap;
    setOptimistic((cur) => ({ ...cur, [fn]: next }));
    setResult(null);
    try {
      // the 200 body is the view and is already in the store (E58): no follow-up read, the done line follows its switch
      const v = await putFunction(fn, next);
      if (fn === "energy") void refreshDisplay(); // the effective start screen follows the switch
      if (newestTap()) setResult({ kind: "done", fn, on: v[fn].on });
    } catch (err) {
      void refreshFunctions(); // the server may have stored it before the connection broke: one read
      if (fn === "energy" && err instanceof ApiError && err.code === ENERGY_CONSENT_REQUIRED) {
        // the consent is not the current one (another device, a new version): show it again, no failure line
        if (newest()) setSheet(true);
      } else if (newestTap()) setResult(isDemoRefusal(err) ? { kind: "demo", fn } : { kind: "failed", fn, next });
    } finally {
      if (newest()) {
        setOptimistic((cur) => {
          const { [fn]: _gone, ...rest } = cur;
          void _gone;
          return rest;
        });
      }
    }
  }

  /** B5: the retry button goes away when the save starts: the focus goes back to the row's switch first. */
  function retry(fn: FunctionName, next: boolean) {
    panel.current?.querySelector<HTMLInputElement>(`[data-fn="${fn}"] [role="switch"]`)?.focus();
    void save(fn, next);
  }

  /** The start row (ADR 0034 section 1.3): `PUT /api/display {startScreen}`; Off = TODAY. A failed write puts the switch back. */
  async function saveStart(next: boolean) {
    const mine = ++startSaves.current;
    setStartOpt(next);
    setStartFailed(false);
    try {
      await saveDisplay({ startScreen: next ? "ENERGY" : "TODAY" });
    } catch (err) {
      if (err instanceof ApiError && err.code === ENERGY_OFF) void refreshFunctions();
      if (startSaves.current === mine) setStartFailed(true);
    } finally {
      if (startSaves.current === mine) setStartOpt(null);
    }
  }

  const line = (fn: FunctionName): ReactNode => {
    if (!result || !("fn" in result) || result.fn !== fn) return null;
    if (result.kind === "done") {
      return (
        <p className="fn-result" role="status">
          {fn === "energy" ? e[energyDone(result.on, view)] : o[`fn.done.${fn}.${result.on ? "on" : "off"}`]}
        </p>
      );
    }
    if (result.kind === "demo") {
      return (
        <p className="fn-result" role="alert">
          {auth.demo.readOnly}
        </p>
      );
    }
    return (
      <p className="fn-result" role="alert">
        {o["fn.saveFailed"]}{" "}
        <button type="button" className="wk-textbtn fn-retry" onClick={() => retry(fn, result.next)}>
          {o["fn.retry"]}
        </button>
      </p>
    );
  };

  /** Energie's row: no reason line; "on" without the current consent opens the sheet and leaves the switch where it is. */
  const energyRow = (row: EnergyRow) => {
    const startOn = startOpt ?? display.view?.startScreen === "ENERGY";
    return (
      <div className="fn-item" key="energy" data-fn="energy">
        <Toggle
          label={e["fn.energy"]}
          consequence={{ on: e["fn.energy.on"], off: e["fn.energy.off"] }}
          checked={optimistic.energy ?? row.on}
          onChange={(next) => (next && row.consent !== "CURRENT" ? setSheet(true) : void save("energy", next))}
        />
        {line("energy")}
        {row.on && (
          <div className="fn-start" data-fn="energy-start">
            <Toggle label={e["fn.energy.start"]} sub={e["fn.energy.start.sub"]} checked={startOn} onChange={(next) => void saveStart(next)} />
            {startFailed && (
              <p className="fn-result" role="alert">
                {e["display.failed"]}
              </p>
            )}
          </div>
        )}
      </div>
    );
  };

  const switchRow = (fn: FunctionName, row: FunctionRow | EnergyRow) => {
    if (fn === "energy") return energyRow(row as EnergyRow);
    const on =
      fn === "week" ? o["fn.week.on"] : noGarmin ? (fn === "food" ? o["fn.food.on.noGarmin"] : o["fn.weight.on.noGarmin"]) : fn === "food" ? o["fn.food.on"] : o["fn.weight.on"];
    // B15: while a save of a different value runs, the old reason (about the old state) is not shown
    const saving = optimistic[fn] !== undefined && optimistic[fn] !== row.on;
    return (
      <div className="fn-item" key={fn} data-fn={fn}>
        <Toggle label={o[`fn.${fn}`]} consequence={{ on, off: o[`fn.${fn}.off`] }} reason={saving ? null : whyLine(o, fn, row as FunctionRow)} checked={optimistic[fn] ?? row.on} onChange={(next) => void save(fn, next)} />
        {line(fn)}
        {fn === "food" && door && <Row href={BODY_HREF} label={o["fn.bodyData"]} value={null} first />}
      </div>
    );
  };

  /** The consent sheet; the page renders it after its rows. Closing it ("Niet nu") leaves Energie off and the focus on its switch. */
  const energySheet = sheet ? (
    <EnergyEnableSheet
      outdated={view.energy.consent === "OUTDATED"}
      onClose={() => {
        setSheet(false);
        panel.current?.querySelector<HTMLInputElement>('[data-fn="energy"] [role="switch"]')?.focus();
      }}
      onEnabled={(v) => {
        setSheet(false);
        void refreshDisplay();
        setResult({ kind: "done", fn: "energy", on: v.energy.on });
        panel.current?.querySelector<HTMLInputElement>('[data-fn="energy"] [role="switch"]')?.focus();
      }}
    />
  ) : null;

  return { panel, switchRow, setResult, result, energySheet };
}

function Ready({ view }: { view: FunctionsView }) {
  const { onboarding, auth } = useT();
  const o = onboarding.words;
  const [announce, setAnnounce] = useState("");
  const noGarmin = view.garmin !== "CONNECTED";
  // D93 C2: the startdoel door sits under Eten while Eten is on and (no Garmin, or a body row exists)
  const body = useQuiet("functions-body", getFoodBody);
  const hasBody = body.state === "ready" && !!body.data?.body;
  const door = view.food.on && (noGarmin || hasBody);
  const { panel, switchRow, setResult, result, energySheet } = useFunctionSwitches(view, door);

  async function answerNo() {
    setResult(null);
    try {
      await answerNoGarmin(); // the 200 view is in the store: the block turns into the NONE block
      setAnnounce(o["fn.noGarmin"]);
    } catch (e) {
      const connected = e instanceof ApiError && e.code === GARMIN_CONNECTED;
      setResult(connected ? { kind: "garmin-connected" } : { kind: "garmin-failed", demo: isDemoRefusal(e) });
      // E58: any failed PUT sends one GET (the server may have stored it); only the 409 line waits for it (B2)
      if (connected) await refreshFunctions();
      else void refreshFunctions();
    }
  }

  return (
    <div className="fn-page" data-state="ready">
      <p className="fn-lede">{o["fn.settings.lede"]}</p>
      <div className="nf-rows fn-panel" ref={panel}>
        {switchRow("week", view.week)}
        {switchRow("food", view.food)}
        {switchRow("weight", view.weight)}
        {switchRow("energy", view.energy)}
        <Row href="/settings/coach" label={o["coach.name"]} value={view.coach.on ? o["fn.coach.on"] : o["fn.coach.off"]} />
      </div>
      {noGarmin && (
        <section className="fn-garmin" aria-label={o["garmin.name"]}>
          {view.garmin === "NONE" && <p className="fn-lede">{o["fn.noGarmin"]}</p>}
          <div className="nf-rows fn-panel">
            <Row href="/settings#garmin" label={o["fn.connectGarmin"]} value={null} first />
          </div>
          {view.garmin === "PENDING" && (
            <button type="button" className="wk-textbtn fn-plain" onClick={() => void answerNo()}>
              {o["fn.noGarminAnswer"]}
            </button>
          )}
        </section>
      )}
      {/* page-level: the 409 turns the mode CONNECTED, which takes the Garmin block away, and the line must stay (B2) */}
      {result?.kind === "garmin-connected" && (
        <p className="fn-result" role="alert">
          {o["fn.error.GARMIN_CONNECTED"]}
        </p>
      )}
      {result?.kind === "garmin-failed" && (
        <p className="fn-result" role="alert">
          {result.demo ? auth.demo.readOnly : o["fn.saveFailed"]}
        </p>
      )}
      <p className="ui-sr" role="status">
        {announce}
      </p>
      <p className="nf-foot">{o["fn.settings.notify"]}</p>
      {energySheet}
    </div>
  );
}
