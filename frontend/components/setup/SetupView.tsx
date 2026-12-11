"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { MealieServerForm } from "@/components/settings/MealieServerForm";
import { PageError } from "@/components/home/PageState";
import { PageLoading } from "@/components/home/PageState";
import { Chevron } from "@/components/ui/Chevron";
import { PageHeader } from "@/components/ui/PageHeader";
import { useKeyedRead } from "@/components/useKeyedRead";
import { useAdmin } from "@/components/week/useAdmin";
import { useW } from "@/components/week/useW";
import { useFunctions } from "@/lib/functions";
import { dismissSetup, getSetup, type Setup, type SetupStepId } from "@/lib/api";
import "@/components/week/week.css";
import "@/components/settings/coach-settings.css";
import "@/app/settings/settings.css";
import "./setup.css";

const KNOWN: SetupStepId[] = ["GARMIN_KEY", "GOAL", "MEALIE_SERVER", "MEALIE_TOKEN", "CALENDAR", "COACH_MODEL", "COACH_ON"];

/** Where each step is done: the existing card or form. Secret steps are web-only (D44). */
const WHERE: Partial<Record<SetupStepId, string>> = {
  GARMIN_KEY: "/settings",
  GOAL: "/settings/coach?edit=pace", // F23: opens the profile form at the direction control (people with the coach off too)
  MEALIE_TOKEN: "/settings/koppelingen",
  CALENDAR: "/settings/koppelingen",
  COACH_MODEL: "/settings/coach",
  COACH_ON: "/settings/coach",
};

/**
 * The first-time setup (ADR 0021 R15.4 + R16.6): the steps in the server's order, each marked done or linking to the card
 * or form that does it. Every step is skippable: "Naar je week" leaves without a word, "Niet meer tonen" dismisses it.
 */
export function SetupView() {
  const { w, t } = useW();
  const o = t.onboarding.words;
  const { flags } = useFunctions();
  const router = useRouter();
  const admin = useAdmin();
  const first = useKeyedRead<Setup>("setup", getSetup);
  const [fresh, setFresh] = useState<Setup | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const title = w("setup.title");
  const settings = { href: "/settings", label: t.common.nav.settings };
  const reload = useCallback(async () => {
    try {
      setFresh(await getSetup());
    } catch {
      // keep what is shown
    }
  }, []);
  // The checklist is state the user changes on other pages: coming back (focus, a visible tab) reads it again, so it
  // never shows a stale "Instellen" for something that is done.
  useEffect(() => {
    const on = () => {
      if (document.visibilityState !== "hidden") void reload();
    };
    window.addEventListener("focus", on);
    window.addEventListener("pageshow", on);
    document.addEventListener("visibilitychange", on);
    return () => {
      window.removeEventListener("focus", on);
      window.removeEventListener("pageshow", on);
      document.removeEventListener("visibilitychange", on);
    };
  }, [reload]);
  const outcome = first.outcome;
  if (outcome === null && !fresh) return <PageLoading title={title} back={settings} text={t.status.loading} />;
  const failure = outcome !== null && typeof outcome === "object" && "ok" in outcome && (outcome as { ok: unknown }).ok === false ? (outcome as { error: unknown }).error : null;
  if (!fresh && failure !== null) return <PageError title={title} back={settings} error={failure} onRetry={first.retry} fallback={w("settings.loadError")} />;
  const setup = fresh ?? (outcome as Setup);

  async function dismiss() {
    setBusy(true);
    setFailed(false);
    try {
      await dismissSetup();
      router.push("/week");
    } catch {
      setFailed(true);
      setBusy(false);
    }
  }

  // a step id this client has no words for (a newer server) is not drawn as a raw code; the admin step is the admin's
  const steps = setup.steps.filter((s) => KNOWN.includes(s.id) && (s.id !== "MEALIE_SERVER" || admin));
  return (
    <>
      <PageHeader title={title} sub={flags.week ? w("setup.lede") : o["setup.ledeNoPlan"]} back={settings} />
      <main className="ui-main st-main su-main" data-state="ready">
        <ol className="su-steps">
          {steps.map((s) => {
            const name = w(`setup.step.${s.id}`);
            const href = WHERE[s.id];
            return (
              <li key={s.id} className="su-step" data-step={s.id} data-done={s.done || undefined}>
                {/* W14: the whole not-done row is the link; "klaar" and "Instellen ›" end on the same edge (one right column) */}
                {s.done ? (
                  <div className="su-line">
                    <span className="su-title">{name}</span>
                    <span className="su-state su-done">
                      <span aria-hidden="true">■ </span>
                      {w("setup.done")}
                      <span className="su-gap" aria-hidden="true" />
                    </span>
                  </div>
                ) : href ? (
                  <Link className="su-line su-link" href={href} aria-label={`${w("setup.open")}: ${name}`}>
                    <span className="su-title">{name}</span>
                    <span className="su-state">
                      {w("setup.open")}
                      <Chevron />
                    </span>
                  </Link>
                ) : (
                  <div className="su-line">
                    <span className="su-title">{name}</span>
                  </div>
                )}
                {s.id === "MEALIE_SERVER" && <MealieServerForm onSaved={() => void reload()} />}
              </li>
            );
          })}
        </ol>
        {failed && (
          <p className="cs-err" role="alert">
            {w("action.notSaved")}
          </p>
        )}
        <div className="su-foot">
          {/* disabled = hidden: "Niet meer tonen" only while there is something to dismiss (W15) */}
          {setup.show && (
            <button type="button" className="wk-textbtn wk-flush" disabled={busy} onClick={() => void dismiss()}>
              {w("setup.dismiss")}
            </button>
          )}
          {/* E50: /week is a hidden route with Weekplan off: the way out is Vandaag */}
          <Link className="wk-primary" href={flags.week ? "/week" : "/"}>
            {flags.week ? w("setup.continue") : o["coach.toToday"]}
          </Link>
        </div>
      </main>
    </>
  );
}
