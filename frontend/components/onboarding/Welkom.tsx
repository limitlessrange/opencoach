"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { ShellNav } from "@/components/ui/AppShell";
import { useW } from "@/components/week/useW";
import { finishOnboarding, ONBOARDING_STEPS, putOnboardingStep, readOnboarding, type FunctionsView, type OnboardingStep, type SyncStatus } from "@/lib/api";
import { LargeTextRow } from "@/components/settings/DisplaySettings";
import { refreshDisplay, useStartScreen } from "@/lib/display";
import { nb } from "@/lib/food";
import { refreshFunctions, useFunctions } from "@/lib/functions";
import { WELKOM_PATH } from "@/lib/onboarding";
import { fill } from "@/lib/planWords";
import { CoachStep } from "./CoachStep";
import { PREVIEW_PUSH, PREVIEW_READY } from "./WelkomPreview";
import { FunctionsStep } from "./FunctionsStep";
import { GarminStep } from "./GarminStep";
import { useFirstSync, WeekStrip } from "./WeekStrip";
import "./onboarding.css";

const SLUG: Record<OnboardingStep, string> = { WELCOME: "welkom", GARMIN: "garmin", FUNCTIONS: "functies", COACH: "coach" };
const urlOf = (s: OnboardingStep) => (s === "WELCOME" ? WELKOM_PATH : `${WELKOM_PATH}?step=${SLUG[s]}`);
const stepOfUrl = (): OnboardingStep => {
  const slug = new URLSearchParams(window.location.search).get("step");
  return ONBOARDING_STEPS.find((s) => SLUG[s] === slug) ?? "WELCOME";
};
const BACK: Partial<Record<OnboardingStep, OnboardingStep>> = { GARMIN: "WELCOME", FUNCTIONS: "GARMIN", COACH: "FUNCTIONS" };
const NUMBER: Partial<Record<OnboardingStep, 1 | 2 | 3>> = { GARMIN: 1, FUNCTIONS: 2, COACH: 3 };

/**
 * `/welkom` (ADR 0033 section 2, D94): Welkom and three captioned steps. The server's `step` wins on load; every navigation
 * (Terug and the browser's back included) writes the step before it moves; the flow ends only through `finish`. The window
 * regaining focus reads `GET /api/onboarding` again: `show: false` closes the flow onto Vandaag, another step (another
 * device wrote it) is followed. Any non-200 of the read is no flow.
 */
export function Welkom() {
  const router = useRouter();
  const { onboarding, status: statusWords } = useT();
  const { w } = useW(); // optin.title is ADR 0021's row, reused unchanged
  const o = onboarding.words;
  const [step, setStep] = useState<OnboardingStep | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<(() => void) | null>(null);
  const current = useRef<OnboardingStep | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const flowRef = useRef<HTMLElement>(null);
  const wide = useWide(flowRef, step !== null);
  const fns = useFunctions();
  const start = useStartScreen();
  const view = fns.view;
  const sync = useFirstSync(!!step && (step === "FUNCTIONS" || step === "COACH") && view?.garmin === "CONNECTED");

  const show = useCallback((s: OnboardingStep) => {
    current.current = s;
    setStep(s);
  }, []);

  // load: the server's step wins; no flow (show false, any non-200) = Vandaag
  useEffect(() => {
    let live = true;
    void refreshFunctions();
    void refreshDisplay();
    void readOnboarding().then((v) => {
      if (!live || !v) return;
      if (!v.show) return router.replace("/");
      window.history.replaceState(null, "", urlOf(v.step));
      show(v.step);
    });
    return () => {
      live = false;
    };
  }, [router, show]);

  // resume on focus, and the browser's back / forward
  useEffect(() => {
    const onFocus = () => {
      void readOnboarding().then((v) => {
        if (!v) return; // a step write or finish was sent after this read: its answer is old (E63)
        if (!v.show) return router.replace("/");
        if (current.current !== null && v.step !== current.current) {
          window.history.replaceState(null, "", urlOf(v.step));
          show(v.step); // another device wrote it: catch up, nothing to write
        }
      });
    };
    const onPop = () => {
      const s = stepOfUrl();
      if (s === current.current) return;
      show(s);
      const write = () =>
        putOnboardingStep(s).then(
          (v) => {
            setFailed(null);
            if (v && !v.show) router.replace("/");
          },
          () => setFailed(() => write),
        );
      void write();
    };
    window.addEventListener("focus", onFocus);
    window.addEventListener("popstate", onPop);
    return () => {
      window.removeEventListener("focus", onFocus);
      window.removeEventListener("popstate", onPop);
    };
  }, [router, show]);

  // focus moves to the heading on every step (no scroll: the page already starts at the top)
  useEffect(() => {
    if (step) heading.current?.focus({ preventScroll: true });
  }, [step]);

  /** Every navigation writes the step; a failed write keeps the person where they are with the one failure line. */
  async function go(next: OnboardingStep) {
    setBusy(true);
    setFailed(null);
    try {
      const v = await putOnboardingStep(next);
      if (v && !v.show) return router.replace("/"); // finished on another device (E63)
    } catch {
      setFailed(() => () => void go(next));
      setBusy(false);
      return;
    }
    window.history.pushState(null, "", urlOf(next));
    show(next);
    setBusy(false);
  }

  /** The only exits: finish, then leave. Failure keeps the step and shows the line. */
  async function finish(via: "DONE" | "LATER", to: "/" | "/coach") {
    setBusy(true);
    setFailed(null);
    try {
      await finishOnboarding(via);
    } catch {
      setFailed(() => () => void finish(via, to));
      setBusy(false);
      return;
    }
    router.replace(to); // replace: Back from Vandaag must not land on a /welkom that bounces
  }

  if (step === null) {
    return (
      <div className="ui-content ob-content">
        <main className="ob-flow" data-state="loading" aria-busy="true">
          <p role="status" className="ui-sr">
            {statusWords.loading}
          </p>
          <div className="ob-col">
            <div className="ui-skel ob-skel-h" />
            <div className="ui-skel ob-skel-p" />
          </div>
        </main>
      </div>
    );
  }

  const n = NUMBER[step];
  const name = step === "GARMIN" ? o["garmin.name"] : step === "FUNCTIONS" ? o["fn.name"] : o["coach.name"];
  const title = step === "WELCOME" ? o["welcome.title"] : step === "GARMIN" ? o["garmin.title"] : step === "FUNCTIONS" ? o["fn.title"] : w("optin.title");
  const back = BACK[step];
  const garmin = view?.garmin ?? "CONNECTED";
  const todayParts = view
    ? [o["fn.part.advice"], ...(view.week.on ? [o["fn.part.plan"]] : []), ...(view.food.on ? [o["fn.part.food"]] : []), ...(view.weight.on ? [o["fn.part.weight"]] : []), ...(view.coach.on ? [o["fn.part.note"]] : [])]
    : [];
  const todayLine = fill(o["fn.today"], { parts: todayParts.join(nb(" · ")) }); // no line starts with the dot

  const stepBody = () => {
    if (step === "WELCOME") {
      return (
        <>
          <p className="ob-lede ob-ink">{o["welcome.lede"]}</p>
          <ul className="ob-steps">
            <li>{o["welcome.step.garmin"]}</li>
            <li>{o["welcome.step.functions"]}</li>
            <li>{o["welcome.step.coach"]}</li>
          </ul>
          <LargeTextRow />
          <p className="ob-foot ob-ink2">{o["welcome.time"]}</p>
          <div className="ob-actions">
            <button type="button" className="wk-primary ob-primary" disabled={busy} onClick={() => void go("GARMIN")}>
              {o["welcome.start"]}
            </button>
            <button type="button" className="wk-textbtn ob-plain" disabled={busy} onClick={() => void finish("LATER", "/")}>
              {o["welcome.later"]}
            </button>
          </div>
        </>
      );
    }
    // steps 1-3 need the view; without it (a failed read) the existing load error and a retry
    if (!view) {
      return fns.status === "failed" ? (
        <div className="ob-actions">
          <p className="ob-line" role="alert">
            {statusWords.loadError}
          </p>
          <button type="button" className="wk-textbtn ob-plain" onClick={() => void refreshFunctions()}>
            {o["fn.retry"]}
          </button>
        </div>
      ) : (
        <div className="ui-skel ob-skel-p" aria-busy="true" />
      );
    }
    if (step === "GARMIN") return <GarminStep view={view} busy={busy} onNext={() => void go("FUNCTIONS")} onLater={() => void go("FUNCTIONS")} />;
    if (step === "FUNCTIONS") return <FunctionsStep view={view} busy={busy} onNext={() => void go("COACH")} />;
    return <CoachStep busy={busy} onExit={(to) => void finish("DONE", to)} />;
  };

  return (
    <>
      <div className="ui-content ob-content">
        <main ref={flowRef} className="ob-flow" data-state="ready" data-step={step}>
          <div className="ob-cols">
            <div className="ob-col" key={step}>
              {back && (
                <button type="button" className="wk-textbtn ob-back" disabled={busy} onClick={() => void go(back)}>
                  {o["step.back"]}
                </button>
              )}
              {(step === "FUNCTIONS" || step === "COACH") && <WeekStrip mode={garmin} where="flow" status={sync.status} onConnect={() => void go("GARMIN")} onRetried={() => void sync.reread()} />}
              {n && (
                <p className="ob-caption" aria-hidden="true">
                  {fill(o["step.caption"], { n, name })}
                </p>
              )}
              <h1 ref={heading} tabIndex={-1} className="ob-h1" aria-label={n ? fill(o["step.spoken"], { n, name, title }) : undefined}>
                {title}
              </h1>
              {step === "FUNCTIONS" && view && <p className="ob-today" aria-hidden="true">{todayLine}</p>}
              {stepBody()}
              {failed && (
                <p className="ob-line" role="alert">
                  {o["fn.saveFailed"]}{" "}
                  <button type="button" className="wk-textbtn ob-retry" onClick={failed}>
                    {o["fn.retry"]}
                  </button>
                </p>
              )}
            </div>
            {step === "FUNCTIONS" && wide && (
              <aside className="ob-preview" aria-hidden="true" {...{ inert: true }}>
                <p className="ob-preview-cap">{o["fn.preview"]}</p>
                <PreviewFrame view={view} sync={sync.status} />
              </aside>
            )}
          </div>
        </main>
      </div>
      <ShellNav flags={fns.flags} start={start} active={null} preview phone={step === "FUNCTIONS"} />
      {step === "FUNCTIONS" && (
        <div className="ob-tabcap" aria-hidden="true">
          <p className="ob-tabcap-cap">{o["fn.tabs"]}</p>
          <p className="ob-tabcap-line">{todayLine}</p>
        </div>
      )}
    </>
  );
}

/** True while the flow's content box is two columns wide (the width of the `ob` container query, 900 px at the usual text size). */
export const TWO_COLUMNS_REM = 56.25;
function useWide(target: React.RefObject<HTMLElement | null>, mounted: boolean): boolean {
  const [wide, setWide] = useState(false);
  useEffect(() => {
    const el = target.current;
    if (!mounted || !el || typeof ResizeObserver === "undefined") return;
    const ro = new ResizeObserver((entries) => {
      const w = entries[0]?.contentRect.width ?? el.clientWidth;
      setWide(w >= TWO_COLUMNS_REM * (parseFloat(getComputedStyle(document.documentElement).fontSize) || 16));
    });
    ro.observe(el);
    return () => ro.disconnect();
  }, [target, mounted]);
  return wide;
}

/**
 * The person's real Vandaag at real size in its own box: an inert iframe of `/welkom/preview`. It is a picture (E63): the
 * flow hands it the functions view and the sync status it already holds, on every change and when the frame says it is
 * ready; the frame reads nothing and polls nothing. Mounted only while the flow is two columns wide.
 */
function PreviewFrame({ view, sync }: { view: FunctionsView | null; sync: SyncStatus | null }) {
  const frame = useRef<HTMLIFrameElement>(null);
  const latest = useRef({ view, sync });
  useEffect(() => {
    latest.current = { view, sync };
  }, [view, sync]);
  const push = useCallback(() => {
    const { view: v, sync: s } = latest.current;
    if (v) frame.current?.contentWindow?.postMessage({ type: PREVIEW_PUSH, functions: v, sync: s }, window.location.origin);
  }, []);
  useEffect(push, [push, view, sync]);
  useEffect(() => {
    const on = (e: MessageEvent) => {
      if (e.origin === window.location.origin && e.source === frame.current?.contentWindow && (e.data as { type?: unknown } | null)?.type === PREVIEW_READY) push();
    };
    window.addEventListener("message", on);
    return () => window.removeEventListener("message", on);
  }, [push]);
  return <iframe ref={frame} className="ob-frame" src="/welkom/preview" title="" tabIndex={-1} aria-hidden="true" />;
}
