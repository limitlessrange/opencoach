"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Toggle } from "@/components/notify/Toggle";
import { Chevron } from "@/components/ui/Chevron";
import { useW } from "@/components/week/useW";
import { SettingsLoadError } from "./SettingsSkeleton";
import { ApiError, ENERGY_OFF, type AccentChoice, type ColourMode, type DisplayView } from "@/lib/api";
import { previewLook, refreshDisplay, revertLook, saveDisplay, useDisplay } from "@/lib/display";
import { refreshFunctions, useFunctions } from "@/lib/functions";
import "@/components/notify/notify.css";
import "@/components/energy/energy.css";
import "./functions.css";
import "./appearance.css";

/**
 * "Grote letters en veel contrast" (ADR 0034 section 1.5): one switch, saved on tap. The 200 body sets `<html data-display>`,
 * so the page you are on is the preview. A failed write puts the switch back and says so; the newest tap wins.
 */
export function LargeTextRow() {
  const { energy } = useT();
  const e = energy.words;
  const { view } = useDisplay();
  const [opt, setOpt] = useState<boolean | null>(null);
  const [failed, setFailed] = useState(false);
  const saves = useRef(0);

  async function save(next: boolean) {
    const mine = ++saves.current;
    setOpt(next);
    setFailed(false);
    try {
      await saveDisplay({ largeText: next });
    } catch {
      if (saves.current === mine) setFailed(true);
    } finally {
      if (saves.current === mine) setOpt(null);
    }
  }

  return (
    <div className="fn-item" data-display-row="large">
      <Toggle label={e["display.large"]} sub={e["display.large.sub"]} checked={opt ?? view?.largeText ?? false} onChange={(next) => void save(next)} />
      {failed && (
        <p className="fn-result" role="alert">
          {e["display.failed"]}
        </p>
      )}
    </div>
  );
}

const MODES = [
  { value: "SYSTEM", key: "display.mode.system" },
  { value: "DARK", key: "display.mode.dark" },
  { value: "LIGHT", key: "display.mode.light" },
] as const;
const ACCENTS = [
  { value: "VOLT", key: "display.accent.volt" },
  { value: "FLARE", key: "display.accent.flare" },
  { value: "PULSE", key: "display.accent.pulse" },
] as const;

/**
 * "Licht of donker" (3 choices) and "Kleur" (Volt, Flare, Pulse as swatch radios) of V5-2 (ADR 0034 section 17). A tap
 * applies at once: the `<html>` attributes change before the PUT answers; a failed PUT puts them back and says so, and only
 * the newest tap may do either.
 */
export function AppearanceRows({ view }: { view: DisplayView }) {
  const { energy } = useT();
  const e = energy.words;
  const [opt, setOpt] = useState<{ colourMode?: ColourMode; accent?: AccentChoice }>({});
  const [failed, setFailed] = useState(false);
  const saves = useRef(0);
  const mode = opt.colourMode ?? view.colourMode;
  const accent = opt.accent ?? view.accent;

  async function save(patch: { colourMode?: ColourMode; accent?: AccentChoice }) {
    const mine = ++saves.current;
    setOpt((o) => ({ ...o, ...patch }));
    setFailed(false);
    previewLook({ colourMode: patch.colourMode ?? mode, accent: patch.accent ?? accent });
    try {
      await saveDisplay(patch);
    } catch {
      if (saves.current === mine) {
        revertLook();
        setFailed(true);
      }
    } finally {
      if (saves.current === mine) setOpt({});
    }
  }

  return (
    <>
      <section className="es-group" aria-labelledby="display-mode-h">
        <h2 id="display-mode-h">{e["display.mode"]}</h2>
        <div className="es-seg" role="group" aria-labelledby="display-mode-h">
          {MODES.map((m) => (
            <button key={m.value} type="button" aria-pressed={mode === m.value} onClick={() => mode !== m.value && void save({ colourMode: m.value })}>
              {e[m.key]}
            </button>
          ))}
        </div>
        <p className="en-p2">{e["display.mode.sub"]}</p>
      </section>
      <section className="es-group" aria-labelledby="display-accent-h">
        <h2 id="display-accent-h">{e["display.accent"]}</h2>
        <div className="ds-swatches" role="radiogroup" aria-labelledby="display-accent-h">
          {ACCENTS.map((a) => (
            <label key={a.value} className="ds-swatch" data-on={accent === a.value}>
              <input type="radio" name="display-accent" value={a.value} checked={accent === a.value} onChange={() => void save({ accent: a.value })} />
              <span className="ds-dot" data-accent={a.value.toLowerCase()} aria-hidden="true" />
              <span>{e[a.key]}</span>
            </label>
          ))}
        </div>
        <p className="en-p2">{e["display.accent.sub"]}</p>
      </section>
      {failed && (
        <p className="fn-result" role="alert">
          {e["display.failed"]}
        </p>
      )}
    </>
  );
}

/** Instellingen › Weergave: large text, the colour mode and accent, and the start screen (Vandaag | Energie, the latter only while Energie is on). */
export function DisplaySettings() {
  const { energy, onboarding } = useT();
  const e = energy.words;
  const { w } = useW();
  const { view, status } = useDisplay();
  const fns = useFunctions();
  const [opt, setOpt] = useState<"TODAY" | "ENERGY" | null>(null);
  const [failed, setFailed] = useState(false);
  const saves = useRef(0);
  useEffect(() => {
    void refreshDisplay();
    void refreshFunctions();
  }, []);

  if (!view) {
    if (status === "failed") return <SettingsLoadError message={w("settings.loadError")} onRetry={() => void refreshDisplay()} />;
    return (
      <div className="fn-page" data-state="loading" aria-busy="true">
        <div className="ui-skel fn-skel-row" />
        <div className="ui-skel fn-skel-row" />
      </div>
    );
  }

  const energyOn = fns.view?.energy.on ?? view.startScreen === "ENERGY";
  const shown = opt ?? (energyOn ? view.startScreen : "TODAY");

  async function pick(next: "TODAY" | "ENERGY") {
    const mine = ++saves.current;
    setOpt(next);
    setFailed(false);
    try {
      await saveDisplay({ startScreen: next });
    } catch (err) {
      if (err instanceof ApiError && err.code === ENERGY_OFF) void refreshFunctions();
      if (saves.current === mine) setFailed(true);
    } finally {
      if (saves.current === mine) setOpt(null);
    }
  }

  const options = [
    { value: "TODAY" as const, label: e["display.start.today"] },
    { value: "ENERGY" as const, label: e["display.start.energy"] },
  ];
  return (
    <div className="fn-page es-page es-display">
      <LargeTextRow />
      <AppearanceRows view={view} />
      <section className="es-group" aria-labelledby="display-start-h">
        <h2 id="display-start-h">{e["display.start"]}</h2>
        {energyOn && (
          <div className="es-seg" role="group" aria-labelledby="display-start-h">
            {options.map((o) => (
              <button
                key={o.value}
                type="button"
                aria-pressed={shown === o.value}
                onClick={() => {
                  if (shown !== o.value) void pick(o.value);
                }}
              >
                {o.label}
              </button>
            ))}
          </div>
        )}
        <p className="en-p2">{energyOn ? e["display.start.sub"] : e["display.start.needsEnergy"]}</p>
        {!energyOn && (
          <Link className="en-door" href="/settings/functies">
            <span>{onboarding.words["fn.hidden.link"]}</span>
            <Chevron />
          </Link>
        )}
        {failed && (
          <p className="fn-result" role="alert">
            {e["display.failed"]}
          </p>
        )}
      </section>
    </div>
  );
}
