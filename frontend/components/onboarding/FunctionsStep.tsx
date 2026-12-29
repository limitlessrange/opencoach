"use client";

import { useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { useFunctionSwitches } from "@/components/settings/FunctionsSettings";
import { SetupQuestion } from "@/components/planning/SetupQuestion";
import { Track } from "@/components/ui/Track";
import { useQuiet } from "@/components/week/useQuiet";
import { getCoachProfile, putCoachProfile, type FunctionsView, type WeightDirection } from "@/lib/api";
import { DEFAULT_PACE } from "@/lib/food";
import { withoutFixedMeals } from "@/lib/fixedMeals";
import { announceRefresh } from "@/lib/refresh";
import { directionOfProfile } from "@/lib/todayGoal";

const DIRECTIONS: WeightDirection[] = ["LOSE", "HOLD", "GAIN"];

/**
 * Flow step 2 (D94): the strip (CONNECTED; PENDING its `strip.noKey`), lede, "Altijd aan", the D93 panel of three switch rows
 * (the same rows and saves as Instellingen › Functies, no coach row, no Garmin block, no door), the optional weight
 * direction while Eten or Gewicht is on, and "Verder". Every switch saves on tap.
 */
export function FunctionsStep({ view, onNext, busy }: { view: FunctionsView; onNext: () => void; busy: boolean }) {
  const { onboarding, food } = useT();
  const o = onboarding.words;
  const { panel, switchRow, energySheet } = useFunctionSwitches(view);
  const profile = useQuiet("flow-profile", getCoachProfile);
  const [chosen, setChosen] = useState<WeightDirection | null | undefined>(undefined);
  const [dirFailed, setDirFailed] = useState(false);
  const shown = chosen !== undefined ? chosen : profile.state === "ready" ? directionOfProfile(profile.data) : null;

  async function pick(d: WeightDirection) {
    if (profile.state !== "ready") return;
    setDirFailed(false);
    const before = chosen;
    setChosen(d);
    try {
      // the Settings direction control's write with its default pace (ADR 0022 F23)
      const saved = await putCoachProfile({ ...withoutFixedMeals(profile.data), weightDirection: d, weightPaceKgPerWeek: DEFAULT_PACE[d] });
      setChosen(directionOfProfile(saved));
      announceRefresh(["profile"]);
    } catch {
      setChosen(before);
      setDirFailed(true);
    }
  }

  const noGarmin = view.garmin !== "CONNECTED";
  return (
    <>
      <p className="ob-lede">{noGarmin ? o["fn.lede.noGarmin"] : o["fn.lede"]}</p>
      <p className="ob-sub">{o["fn.always"]}</p>
      <div className="nf-rows fn-panel" ref={panel}>
        {switchRow("week", view.week)}
        {switchRow("food", view.food)}
        {switchRow("weight", view.weight)}
        {switchRow("energy", view.energy)}
      </div>
      {energySheet}
      <SetupQuestion view={view} />
      {(view.food.on || view.weight.on) && (
        <section className="ob-dir" aria-label={o["fn.dir.title"]}>
          <h2 className="ob-h2">{o["fn.dir.title"]}</h2>
          <Track<WeightDirection>
            label={o["fn.dir.title"]}
            value={shown}
            onSelect={(d) => void pick(d)}
            options={DIRECTIONS.map((d) => ({ value: d, label: food.words[`profile.direction.short.${d}`] }))}
          />
          <p className="ob-sub">{o["fn.dir.later"]}</p>
          {dirFailed && (
            <p className="ob-line" role="alert">
              {o["fn.saveFailed"]}
            </p>
          )}
        </section>
      )}
      <div className="ob-actions">
        <button type="button" className="wk-primary ob-primary" disabled={busy} onClick={onNext}>
          {o["fn.next"]}
        </button>
      </div>
    </>
  );
}
