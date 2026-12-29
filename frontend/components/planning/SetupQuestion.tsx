"use client";

import { useRef } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Track } from "@/components/ui/Track";
import type { FunctionsView } from "@/lib/api";
import { retryPlanning, savePlanning, useFunctions } from "@/lib/functions";
import { planningOf } from "@/lib/planning";
import "./planning.css";

type Answer = "yes" | "no";

/**
 * ADR 0051 H6 (look a): the question under the switches of the setup step Functies, before the weight question, only while Weekplan is on and the
 * server knows `planning` (an older server: nothing). A tap saves at once; no answer = nothing is written and "Verder" works. The line under
 * the buttons keeps two lines of height so "Verder" never moves. The answer is the store's (`savePlanning`): the newest tap wins and a stored
 * answer (back in the step) is chosen.
 */
export function SetupQuestion({ view }: { view: FunctionsView }) {
  const { planning: p, onboarding } = useT();
  const w = p.words;
  const o = onboarding.words;
  const { planningTap: tap } = useFunctions();
  const box = useRef<HTMLElement>(null);
  const planning = planningOf(view);
  if (!planning) return null;
  const stored: Answer | null = planning.chosen ? (planning.on ? "yes" : "no") : null;
  const shown: Answer | null = tap?.state === "saving" ? (tap.on ? "yes" : "no") : stored;
  const failed = tap?.state === "failed";
  // the line says what happens only from the server's answer: while a tap is saving it is empty (its height stays)
  const line = tap?.state === "saving" ? "" : stored === "yes" ? w["planning.setup.yes"] : stored === "no" ? w["planning.setup.no"] : o["fn.dir.later"];
  return (
    <section className="pl-setup" aria-label={w["planning.question"]} ref={box}>
      <h2 className="ob-h2">{w["planning.question"]}</h2>
      <Track<Answer>
        label={w["planning.question"]}
        value={shown}
        onSelect={(a) => void savePlanning(a === "yes")}
        options={[
          { value: "yes", label: w["planning.yes"] },
          { value: "no", label: w["planning.no"] },
        ]}
      />
      <div className={`pl-setup-line${failed ? " pl-setup-fail" : ""}`} role="status">
        {failed ? (
          <>
            {o["fn.saveFailed"]}{" "}
            <button
              type="button"
              className="wk-textbtn"
              onClick={() => {
                box.current?.querySelector<HTMLElement>('[role="radio"][tabindex="0"]')?.focus(); // the button goes away: the focus stays on the answer
                void retryPlanning();
              }}
            >
              {o["fn.retry"]}
            </button>
          </>
        ) : (
          line
        )}
      </div>
    </section>
  );
}
