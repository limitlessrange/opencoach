"use client";

import { useEffect, useRef, useState } from "react";
import { OptIn } from "@/components/chat/OptIn";
import { useT } from "@/components/i18n/LangProvider";
import { isLinked, ModelGroup } from "@/components/settings/ModelGroup";
import { useQuiet } from "@/components/week/useQuiet";
import { useW } from "@/components/week/useW";
import { getCoachConnection, getCoachProfile, putCoachProfile, type CoachConnection } from "@/lib/api";
import { withoutFixedMeals } from "@/lib/fixedMeals";
import { rereadFunctions, useFunctions } from "@/lib/functions";

/**
 * Flow step 3 (D94). A model is linked: the consent card inline ("Zet aan", Plain "Zonder coach verder"); after "Zet aan" the
 * result line and "Kennismaken" (Coach tab) with "Naar Vandaag". No model: one sentence, "Taalmodel koppelen" opens the existing
 * model form inline, "Later" leaves the coach off. Every exit finishes DONE (the container does it).
 */
export function CoachStep({ onExit, busy }: { onExit: (to: "/" | "/coach") => void; busy: boolean }) {
  const { w } = useW();
  const { onboarding, status } = useT();
  const o = onboarding.words;
  const conn = useQuiet("flow-coach-connection", getCoachConnection);
  const [connection, setConnection] = useState<CoachConnection | null>(null);
  const [modelOpen, setModelOpen] = useState(false);
  // W8: a coach that is already on (a reload, another device) starts at the result line, not at the consent card
  const fn = useFunctions();
  const [turnedOn, setOn] = useState(false);
  const on = turnedOn || !!fn.view?.coach.on;
  const meet = useRef<HTMLButtonElement>(null);
  // W7: "Zet aan" unmounts the card; focus goes to Kennismaken (only after this step's own "Zet aan")
  useEffect(() => {
    if (turnedOn) meet.current?.focus();
  }, [turnedOn]);
  const current = connection ?? (conn.state === "ready" ? conn.data : null);

  if (conn.state === "loading") return <p className="ob-sub">{status.loading}</p>;
  if (!current) {
    return (
      <div className="ob-actions">
        <p className="ob-line" role="alert">
          {w("settings.loadError")}
        </p>
        <button type="button" className="wk-textbtn ob-plain" onClick={conn.retry}>
          {o["fn.retry"]}
        </button>
        <button type="button" className="wk-textbtn ob-plain" disabled={busy} onClick={() => onExit("/")}>
          {o["coach.later"]}
        </button>
      </div>
    );
  }

  async function turnOn() {
    const profile = await getCoachProfile();
    await putCoachProfile({ ...withoutFixedMeals(profile), enabled: true });
    void rereadFunctions(); // the consent changes the shared read (coach on)
    setOn(true);
  }

  if (on) {
    return (
      <>
        <p className="ob-result" role="status">
          {w("coach.onDone")}
        </p>
        <div className="ob-actions">
          <button ref={meet} type="button" className="wk-primary ob-primary" disabled={busy} onClick={() => onExit("/coach")}>
            {o["coach.meet"]}
          </button>
          <button type="button" className="wk-textbtn ob-plain" disabled={busy} onClick={() => onExit("/")}>
            {o["coach.toToday"]}
          </button>
        </div>
      </>
    );
  }

  if (isLinked(current)) {
    return <OptIn flow={{ label: o["coach.without"] }} providerName={current.providerName ?? null} onCancel={() => onExit("/")} onConfirm={turnOn} />;
  }

  return (
    <>
      <p className="ob-lede ob-ink">{o["coach.noModel"]}</p>
      {modelOpen ? (
        <ModelGroup connection={current} onChanged={setConnection} open onOpenChange={setModelOpen} />
      ) : (
        <div className="ob-actions">
          <button type="button" className="wk-primary ob-primary" onClick={() => setModelOpen(true)}>
            {o["coach.connect"]}
          </button>
          <button type="button" className="wk-textbtn ob-plain" disabled={busy} onClick={() => onExit("/")}>
            {o["coach.later"]}
          </button>
        </div>
      )}
    </>
  );
}
