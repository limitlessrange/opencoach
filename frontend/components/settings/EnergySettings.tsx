"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { EnergyConsentRead } from "@/components/energy/EnergySheet";
import { useT } from "@/components/i18n/LangProvider";
import { Toggle } from "@/components/notify/Toggle";
import { useN } from "@/components/notify/useN";
import { useBrowserPush } from "@/components/notify/useBrowserPush";
import { Chevron } from "@/components/ui/Chevron";
import { useQuiet } from "@/components/week/useQuiet";
import { useW } from "@/components/week/useW";
import { EnergyIcon } from "@/components/energy/EnergyIcons";
import { OwnCategorySheet } from "@/components/energy/EnergyLogSheets";
import {
  ApiError,
  CATEGORY_LIMIT,
  CATEGORY_NOT_FOUND,
  deleteEnergy,
  deleteEnergyCategory,
  getEnergyCategories,
  getEnergyConsent,
  getEnergySettings,
  getNotificationSettings,
  postEnergyCategory,
  putEnergyCategory,
  putEnergySettings,
  putNotificationSettings,
  type EnergyConsent,
  type EnergyIcon as IconName,
  type EnergyOwnCategory,
  type EnergySettings as Stored,
  type NotificationSettings,
  isDemoRefusal,
} from "@/lib/api";
import { refreshDisplay } from "@/lib/display";
import type { Words } from "@/lib/energy";
import { refreshFunctions, useFunctions } from "@/lib/functions";
import { fill } from "@/lib/planWords";
import { SettingsLoadError } from "./SettingsSkeleton";
import "@/components/notify/notify.css";
import "@/components/energy/energy.css";
import "./functions.css";

const LIMIT_MIN = 5;
const LIMIT_MAX = 60;
const LIMIT_STEP = 5;
const DEBOUNCE_MS = 600;

type Loaded = { settings: Stored; notify: NotificationSettings; consent: EnergyConsent };

/**
 * Instellingen > Energie (ADR 0034 sections 2 and 8, design section 6): the low-energy notification, the limit (a stepper,
 * 5 to 60 in steps of 5), the medication answer, the accepted agreements, and the wipe behind a second step. Every control
 * saves on its own; the newest tap wins, a failed save puts the control back and says so. Own-activity rows come with E10.
 */
export function EnergySettings() {
  const { energy, onboarding } = useT();
  const e = energy.words;
  const o = onboarding.words;
  const { w } = useW();
  const fns = useFunctions();
  const read = useQuiet<Loaded>("energy-settings", () =>
    Promise.all([getEnergySettings(), getNotificationSettings(), getEnergyConsent()]).then(([settings, notify, consent]) => ({ settings, notify, consent })),
  );
  const loaded = read.state === "ready" ? read.data : null;
  const failed = read.state === "failed";
  const [wiped, setWiped] = useState(false);
  useEffect(() => {
    void refreshFunctions();
  }, []);

  const door = (
    <Link className="fn-hidden-link" href="/settings/functies">
      {o["fn.hidden.link"]}
      <Chevron />
    </Link>
  );
  if (wiped) {
    return (
      <div className="es-page" data-state="wiped">
        <WipedLine>{e["energy.wipe.done"]}</WipedLine>
        {door}
      </div>
    );
  }
  if (fns.view && !fns.view.energy.on) {
    return (
      <div className="es-page" data-state="off">
        <p className="en-p">{e["fn.hidden.energy"]}</p>
        {door}
      </div>
    );
  }
  if (failed) return <SettingsLoadError message={w("settings.loadError")} onRetry={read.retry} />;
  if (!loaded) {
    return (
      <div className="es-page" data-state="loading" aria-busy="true">
        <div className="ui-skel es-skel" />
        <div className="ui-skel es-skel" />
        <div className="ui-skel es-skel" />
      </div>
    );
  }
  return (
    <div className="es-page" data-state="ready">
      <section className="es-group" aria-label={e["energy.settings.pushGroup"]}>
        <div className="es-rows">
          <PushRow notify={loaded.notify} />
          <LimitStepper initial={loaded.settings.threshold} />
          {/* an older server has no such setting: no switch (ADR 0034 section 20.9) */}
          {loaded.settings.questions !== undefined && <QuestionsRow initial={loaded.settings.questions} />}
          {loaded.settings.exercises !== undefined && <ExercisesRow initial={loaded.settings.exercises} />}
        </div>
      </section>
      <MedicationRow initial={loaded.settings.heartRateMedication} />
      <OwnActivities />
      <ConsentRow consent={loaded.consent} />
      <Wipe onWiped={() => setWiped(true)} />
    </div>
  );
}

/** "Gewist. Energie staat uit.": the wipe button is gone, so the line takes the focus (and is announced). */
function WipedLine({ children }: { children: React.ReactNode }) {
  const line = useRef<HTMLParagraphElement>(null);
  useEffect(() => {
    line.current?.focus();
  }, []);
  return (
    <p ref={line} className="en-p en-rule es-wiped" role="status" tabIndex={-1}>
      {children}
    </p>
  );
}

/** Melding bij lage energie: the same value as the Meldingen row (`types.energyLow`), written through the same settings. */
function PushRow({ notify }: { notify: NotificationSettings }) {
  const { energy, onboarding } = useT();
  const e = energy.words;
  const [on, setOn] = useState(notify.types.energyLow ?? false);
  const [failed, setFailed] = useState(false);
  const saves = useRef(0);
  // The switch only means something on a device that can receive it: no push subscription here, the door to Meldingen.
  const { state: browser } = useBrowserPush();

  async function save(next: boolean) {
    const mine = ++saves.current;
    const before = on;
    setOn(next);
    setFailed(false);
    try {
      // The PUT takes the whole body: read the settings again first, so a change made meanwhile (Meldingen, another device)
      // is not overwritten with the copy this page loaded.
      const fresh = await getNotificationSettings();
      // "Vragen over je dag" is left out: this save did not move it (ADR 0035 section 11.16)
      const body = { ...fresh, types: { ...fresh.types, energyLow: next, dayCheck: undefined } };
      await putNotificationSettings(body);
    } catch {
      if (saves.current === mine) {
        setOn(before);
        setFailed(true);
      }
    }
  }
  return (
    <div className="es-item">
      <Toggle label={e["energy.settings.pushGroup"]} sub={e["energy.settings.push.sub"]} checked={on} onChange={(next) => void save(next)} />
      {browser && !browser.subscribed && (
        <Link className="en-door" href="/settings/meldingen">
          <span>{e["energy.push.setup"]}</span>
          <Chevron />
        </Link>
      )}
      {failed && (
        <p className="fn-result" role="alert">
          {onboarding.words["fn.saveFailed"]}
        </p>
      )}
    </div>
  );
}

/** Jouw grens: minus and plus in steps of 5; a tap at the edge says why nothing moved; the write waits 600 ms for the next tap. */
function LimitStepper({ initial }: { initial: number }) {
  const { energy, onboarding } = useT();
  const e = energy.words;
  const [value, setValue] = useState(initial);
  const [edge, setEdge] = useState(false);
  const [failed, setFailed] = useState(false);
  const saved = useRef(initial);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);
  const sends = useRef(0);
  const pending = useRef<number | null>(null);
  // Leaving the page inside the 600 ms: the last tap is sent, not dropped.
  useEffect(
    () => () => {
      if (timer.current) clearTimeout(timer.current);
      if (pending.current !== null) void putEnergySettings({ threshold: pending.current }).catch(() => undefined);
    },
    [],
  );

  function send(next: number) {
    pending.current = null;
    const mine = ++sends.current;
    putEnergySettings({ threshold: next }).then(
      (s) => {
        if (sends.current === mine) {
          saved.current = s.threshold;
          setValue(s.threshold);
        }
      },
      () => {
        if (sends.current === mine) {
          setValue(saved.current);
          setFailed(true);
        }
      },
    );
  }
  function step(delta: number) {
    const next = value + delta;
    if (next < LIMIT_MIN || next > LIMIT_MAX) {
      setEdge(true);
      return;
    }
    setEdge(false);
    setFailed(false);
    setValue(next);
    pending.current = next;
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => send(next), DEBOUNCE_MS);
  }
  return (
    <div className="es-item">
      <div className="es-stepper">
        <div className="tx">
          <b id="es-limit-h">{e["energy.limit.title"]}</b>
          <span>{e["energy.limit.sub"]}</span>
        </div>
        <div className="es-step" role="group" aria-labelledby="es-limit-h">
          <button type="button" aria-label={e["energy.limit.lower"]} aria-disabled={value <= LIMIT_MIN} onClick={() => step(-LIMIT_STEP)}>
            &minus;
          </button>
          <output aria-live="polite">{value}</output>
          <button type="button" aria-label={e["energy.limit.higher"]} aria-disabled={value >= LIMIT_MAX} onClick={() => step(LIMIT_STEP)}>
            +
          </button>
        </div>
      </div>
      {edge && (
        <p className="en-p2" role="status">
          {e["energy.limit.edge"]}
        </p>
      )}
      {failed && (
        <p className="fn-result" role="alert">
          {onboarding.words["fn.saveFailed"]}
        </p>
      )}
    </div>
  );
}

/**
 * Vragen bij opvallende momenten (ADR 0034 section 20.14 "The switch"): saves by itself. A tap shows at once and sends `{"questions": ...}`;
 * a tap while one is open is sent after it, the last one wins; failed = back to what is stored, with the failure line. The line under the
 * switch follows what is shown.
 */
function QuestionsRow({ initial }: { initial: boolean }) {
  const { energy } = useT();
  const e = energy.words;
  return <SwitchRow field="questions" initial={initial} label={e["energy.questions.switch"]} subOf={(on) => e[on ? "energy.questions.on" : "energy.questions.off"]} />;
}

/**
 * Something small at a very low score (ADR 0035 section 12.7): saves exactly as the questions switch, it is the same row. Under it in the same group.
 * Its sub line is one sentence, whatever the switch shows.
 */
function ExercisesRow({ initial }: { initial: boolean }) {
  const { batteries } = useT();
  const w = batteries.words as Words;
  return <SwitchRow field="exercises" initial={initial} label={w["battery.small.switch"]} subOf={() => w["battery.small.switch.sub"]} />;
}

/** One switch of the Energie settings that saves by itself (see `QuestionsRow`); a save sends only its own field, never the other switch. */
function SwitchRow({ field, initial, label, subOf }: { field: "questions" | "exercises"; initial: boolean; label: string; subOf: (on: boolean) => string }) {
  const { energy } = useT();
  const e = energy.words;
  const [on, setOn] = useState(initial);
  const [failed, setFailed] = useState(false);
  const stored = useRef(initial);
  const wanted = useRef<boolean | null>(null);
  const sending = useRef(false);

  async function drain() {
    sending.current = true;
    try {
      while (wanted.current !== null) {
        const next = wanted.current;
        wanted.current = null;
        try {
          const saved = await putEnergySettings({ [field]: next });
          stored.current = saved[field] ?? next;
          if (wanted.current === null) setOn(stored.current);
        } catch {
          // only the last tap decides what is shown when it ends: back to what is stored
          if (wanted.current === null) {
            setOn(stored.current);
            setFailed(true);
          }
        }
      }
    } finally {
      sending.current = false;
    }
  }
  function tap(next: boolean) {
    setOn(next);
    setFailed(false);
    wanted.current = next;
    if (!sending.current) void drain();
  }
  return (
    <div className="es-item">
      <Toggle label={label} sub={subOf(on)} checked={on} onChange={tap} />
      {failed && (
        <p className="fn-result" role="alert">
          {e["energy.saveFailed"]}
        </p>
      )}
    </div>
  );
}

/** Middel dat je hartslag verandert: Ja | Nee; null ("Niet ingevuld") has no selected option. */
function MedicationRow({ initial }: { initial: boolean | null }) {
  const { energy, onboarding } = useT();
  const e = energy.words;
  const [value, setValue] = useState<boolean | null>(initial);
  const [failed, setFailed] = useState(false);
  const saves = useRef(0);
  async function pick(next: boolean) {
    if (next === value) return;
    const mine = ++saves.current;
    const before = value;
    setValue(next);
    setFailed(false);
    try {
      const s = await putEnergySettings({ heartRateMedication: next });
      if (saves.current === mine) setValue(s.heartRateMedication);
    } catch {
      if (saves.current === mine) {
        setValue(before);
        setFailed(true);
      }
    }
  }
  return (
    <section className="es-group" aria-labelledby="es-med-h">
      <h2 id="es-med-h" className="es-title">
        {e["energy.med.label"]}
      </h2>
      <div className="es-seg" role="group" aria-labelledby="es-med-h">
        <button type="button" aria-pressed={value === true} onClick={() => void pick(true)}>
          {e["energy.med.yes"]}
        </button>
        <button type="button" aria-pressed={value === false} onClick={() => void pick(false)}>
          {e["energy.med.no"]}
        </button>
      </div>
      <p className="en-p2">{value === null ? e["energy.med.none"] : e["energy.med.settingsNote"]}</p>
      {failed && (
        <p className="fn-result" role="alert">
          {onboarding.words["fn.saveFailed"]}
        </p>
      )}
    </section>
  );
}

/**
 * Eigen activiteiten · n van 5 (design 6.3): the active own activities, each a row (icon ring + name) that opens the own-activity
 * form prefilled, then the add row (also with none: "0 van 5" and the row say it), which opens the same form empty. Making one here
 * does not log it. At five the add row makes place for the line that says so. The heading is the target of the grid's "limit" link (`#eigen`) and takes the focus there. A write's answer is
 * the new list state (no follow-up read); a failed write sends one read; a 404 means gone elsewhere: read again and close.
 * One counter for the list: a read sent before a write never applies after it.
 */
function OwnActivities() {
  const { energy } = useT();
  const { w } = useW();
  const e = energy.words as Words;
  const [list, setList] = useState<EnergyOwnCategory[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [editing, setEditing] = useState<EnergyOwnCategory | null>(null);
  const [adding, setAdding] = useState(false);
  const seq = useRef(0);
  const form = useRef(0); // which opening of a form this is: a late answer closes only the form that sent it
  const heading = useRef<HTMLHeadingElement>(null);
  const toHeading = () => void setTimeout(() => heading.current?.focus(), 0);
  /** One form at a time: an own activity, "new", or none. */
  function show(what: EnergyOwnCategory | "new" | null) {
    form.current++;
    setEditing(what === "new" ? null : what);
    setAdding(what === "new");
  }

  function load() {
    const mine = ++seq.current;
    getEnergyCategories().then(
      (c) => {
        if (seq.current !== mine) return;
        setList(c.own);
        // gone elsewhere: an open form for an activity that is no longer in the list closes
        setEditing((cur) => (cur && c.own.some((x) => x.id === cur.id) ? cur : null));
        setFailed(false);
      },
      () => {
        if (seq.current === mine) setFailed(true);
      },
    );
  }
  useEffect(() => {
    const counter = seq;
    load();
    return () => {
      counter.current++; // a late answer after leaving the page applies to nothing
    };
  }, []);
  const shown = list !== null;
  // The deep link `#eigen` (from the full grid): the heading is there once the list is, so it takes the focus then.
  useEffect(() => {
    if (shown && window.location.hash === "#eigen") {
      heading.current?.focus();
      heading.current?.scrollIntoView?.({ block: "start" });
    }
  }, [shown]);

  // A write: the sheet closes on success; 404 CATEGORY_NOT_FOUND re-reads and closes; any other failure re-reads once and rethrows. A form
  // that was cancelled meanwhile has nothing to close, and one opened since keeps what is typed in it.
  async function write(run: () => Promise<void>) {
    seq.current++;
    const mine = form.current;
    const close = () => {
      if (form.current !== mine) return;
      show(null);
      toHeading();
    };
    try {
      await run();
      close();
    } catch (err) {
      if (err instanceof ApiError && err.code === CATEGORY_NOT_FOUND) {
        load();
        close();
        return;
      }
      // A refusal (400 invalid, 409 exists) changed nothing: the form says why, no read. Any other failure re-reads once; so does "you have
      // five": this list does not show them all, or the add row would not have been there.
      const refused = err instanceof ApiError && err.status !== null && err.status >= 400 && err.status < 500 && err.code !== CATEGORY_LIMIT;
      if (!refused) load();
      throw err;
    }
  }
  function add(name: string, icon: IconName) {
    return write(async () => {
      const made = await postEnergyCategory(name, icon);
      setList((l) => [...(l ?? []).filter((x) => x.id !== made.id), made]);
    });
  }
  function save(c: EnergyOwnCategory, name: string, icon: IconName) {
    return write(async () => {
      const saved = await putEnergyCategory(c.id, name, icon);
      setList((l) => (l ?? []).map((x) => (x.id === saved.id ? saved : x)));
    });
  }
  function remove(c: EnergyOwnCategory) {
    return write(async () => {
      await deleteEnergyCategory(c.id);
      setList((l) => (l ?? []).filter((x) => x.id !== c.id));
    });
  }

  if (failed && list === null) return <SettingsLoadError message={w("settings.loadError")} onRetry={load} />;
  if (list === null) return <div className="ui-skel es-skel" aria-busy="true" />;
  const full = list.length >= 5;
  return (
    <section className="es-group" aria-labelledby="eigen">
      <h2 id="eigen" ref={heading} tabIndex={-1} className="es-title">
        {e["energy.own.listTitle"]} · <span className="es-count">{fill(e["energy.own.count"], { n: String(list.length) })}</span>
      </h2>
      <div className="es-rows">
        {list.map((c) => (
          <button key={c.id} type="button" className="st-row st-link es-consent es-own" lang="nl" onClick={() => show(c)}>
            <span className="es-own-ring">
              <EnergyIcon name={c.icon} />
            </span>
            <span className="es-own-name">{c.name}</span>
            <Chevron />
          </button>
        ))}
        {!full && (
          <button type="button" className="st-row st-link es-consent es-own" onClick={() => show("new")}>
            <span className="es-own-ring es-own-new">
              <EnergyIcon name="plus" />
            </span>
            <span className="es-own-name">{e["energy.cat.add"]}</span>
          </button>
        )}
      </div>
      {full && <p className="en-p2">{e["energy.own.limitHere"]}</p>}
      {failed && (
        <p className="fn-result" role="alert">
          {w("settings.loadError")}
        </p>
      )}
      {editing && <OwnCategorySheet key={editing.id} initial={editing} onSave={(name, icon) => save(editing, name, icon)} onDelete={() => remove(editing)} onCancel={() => show(null)} />}
      {adding && (
        <OwnCategorySheet
          inSettings
          onSave={add}
          onCancel={() => {
            show(null);
            if (full) toHeading(); // five now: the add row it would go back to is gone
          }}
        />
      )}
    </section>
  );
}

/** Afspraken: "akkoord op {date}"; the row opens the accepted text, read only. */
function ConsentRow({ consent }: { consent: EnergyConsent }) {
  const { energy } = useT();
  const e = energy.words;
  const { locale } = useN();
  const [open, setOpen] = useState(false);
  // The date never breaks inside itself: its spaces are no-break spaces.
  const date = consent.acceptedAt
    ? new Date(consent.acceptedAt).toLocaleDateString(locale, { day: "numeric", month: "long", year: "numeric" }).replace(/ /g, " ")
    : null;
  return (
    <section className="es-group">
      <div className="es-rows">
        <button type="button" className="st-row st-link es-consent" onClick={() => setOpen(true)}>
          <span className="es-consent-tx">
            <span>{e["energy.consent.row"]}</span>
            {date && <span className="es-consent-v">{fill(e["energy.consent.row.value"], { date })}</span>}
          </span>
          <Chevron />
        </button>
      </div>
      {open && <EnergyConsentRead onClose={() => setOpen(false)} />}
    </section>
  );
}

/**
 * Wis mijn energiegegevens: the verb row opens a confirmation that says what goes and what stays; "Annuleren" comes first and
 * has the focus. A failed wipe keeps the confirmation and says so. Done: Energie is off (the server switched it off).
 */
function Wipe({ onWiped }: { onWiped: () => void }) {
  const { energy, batteries, auth } = useT();
  const e = energy.words;
  const [step, setStep] = useState<"idle" | "confirm">("idle");
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<boolean | "demo">(false); // "demo": ADR 0044 D12
  const cancel = useRef<HTMLButtonElement>(null);
  const verb = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (step === "confirm") cancel.current?.focus();
  }, [step]);

  async function wipe() {
    if (busy) return; // aria-disabled keeps the focused button in place, so the press is ignored here
    setBusy(true);
    setFailed(false);
    try {
      await deleteEnergy();
      void refreshFunctions();
      void refreshDisplay();
      onWiped();
    } catch (err) {
      setFailed(isDemoRefusal(err) ? "demo" : true);
      setBusy(false);
    }
  }
  return (
    <section className="es-danger">
      {step === "idle" ? (
        <button ref={verb} type="button" className="es-verb" onClick={() => setStep("confirm")}>
          {e["energy.wipe"]}
        </button>
      ) : (
        <div className="es-confirm" role="group" aria-labelledby="es-wipe-h">
          <b id="es-wipe-h" className="en-p">
            {e["energy.wipe"]}
          </b>
          <p className="en-p">{(batteries.words as Record<string, string>)["battery.wipe.what"]}</p>
          <p className="en-p2">{e["energy.wipe.keeps"]}</p>
          <div className="en-actions en-two">
            <button
              ref={cancel}
              type="button"
              className="en-primary"
              aria-disabled={busy || undefined}
              onClick={() => {
                if (busy) return;
                setStep("idle");
                setFailed(false);
                setTimeout(() => verb.current?.focus(), 0);
              }}
            >
              {e["energy.cancel"]}
            </button>
            <button type="button" className="en-secondary en-heavy" aria-disabled={busy || undefined} onClick={() => void wipe()}>
              {e["energy.wipe.confirm"]}
            </button>
          </div>
          {failed && (
            <p className="en-result" role="alert">
              {failed === "demo" ? auth.demo.readOnly : e["energy.wipe.failed"]}
            </p>
          )}
        </div>
      )}
    </section>
  );
}
