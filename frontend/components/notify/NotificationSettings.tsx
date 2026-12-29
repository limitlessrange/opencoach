"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { Section } from "@/components/ui/Section";
import { Segmented } from "@/components/ui/Segmented";
import { useKeyedRead } from "@/components/useKeyedRead";
import { useW } from "@/components/week/useW";
import { useV } from "@/components/week/useV";
import { joinList } from "@/lib/consent";
import { fill } from "@/lib/planWords";
import { daysText } from "@/lib/fixedMeals";
import { isoToWeekday, weighDaysText } from "@/lib/weigh";
import {
  getNotificationDevices,
  getNotificationSettings,
  postNotificationPause,
  putNotificationSettings,
  type NotificationDevice,
  type NotificationSettings as Settings,
  type NotificationType,
  type WeighCadence,
} from "@/lib/api";
import { isPaused, nextQuietEnd, QUIET_TIME, whenText } from "@/lib/notify";
import { Devices } from "./Devices";
import { ThisDevice } from "./ThisDevice";
import { Toggle } from "./Toggle";
import { readStoredDeviceId, storeDeviceId, unsubscribeBrowser, useBrowserPush } from "./useBrowserPush";
import { useN } from "./useN";
import "./notify.css";

type Loaded = { ok: true; settings: Settings; devices: NotificationDevice[] };
type Section_ = "status" | "types" | "quiet" | "cap" | "details" | "end";

const CADENCES: WeighCadence[] = ["WEEKLY", "BIWEEKLY", "OFF"];
const TYPE_ROWS: [Exclude<NotificationType, "dayCheck">, "T1" | "T3" | "T4" | "T5"][] = [
  ["workout", "T1"],
  ["bodyCheck", "T3"],
  ["garmin", "T4"],
  ["week", "T5"],
];
const isSettings = (x: unknown): x is Settings => typeof x === "object" && x !== null && "types" in x && "enabled" in x;
/** The T2 page's one list in plan mode (D80 section 5): "Op je weegdagen" or "Uit". */
type PlanChoice = "PLAN" | "OFF";
const WEIGH_DOOR = "/settings/coach?edit=weighDays&from=meldingen";

/**
 * Instellingen > Meldingen (D79, ADR 0031 section 6): reads the settings and the devices, then every control saves on its
 * own (no Opslaan). A failed save puts the control back and says `action.notSaved` in that section's footer.
 */
export function NotificationSettings() {
  const { n } = useN();
  const { home } = useT();
  const { outcome, retry } = useKeyedRead<Loaded>("notify", () =>
    Promise.all([getNotificationSettings(), getNotificationDevices()]).then(([settings, devices]) => ({ ok: true, settings, devices })),
  );
  if (outcome === null) {
    return (
      <div className="nf-page" data-state="loading" aria-busy="true">
        <p role="status" className="ui-sr">
          …
        </p>
        <div className="ui-skel nf-skel" />
        <div className="ui-skel nf-skel" />
        <div className="ui-skel nf-skel" />
      </div>
    );
  }
  if (!outcome.ok) {
    return (
      <div className="nf-page" data-state="error">
        <p role="alert" className="nf-err">
          {n("notify.loadError")}
        </p>
        <button type="button" className="wk-primary" onClick={retry}>
          {home.retry}
        </button>
      </div>
    );
  }
  return <Meldingen initial={outcome} />;
}

function Meldingen({ initial }: { initial: Loaded }) {
  const { n, lang, locale } = useN();
  const { w } = useW();
  const { v, f } = useV();
  const { onboarding, energy, batteries } = useT();
  const [settings, setSettings] = useState(initial.settings);
  const latest = useRef(initial.settings);
  const pending = useRef(0);
  const dayCheckMoves = useRef(0);
  const overlapped = useRef(false);
  const rereadDue = useRef(false);
  const readToken = useRef(0);
  const pausing = useRef(0);
  const [devices, setDevices] = useState(initial.devices);
  const [storedId, setStoredId] = useState(readStoredDeviceId);
  const [notice, setNotice] = useState<string | null>(null);
  const [failed, setFailed] = useState<Section_ | null>(null);
  const [weighOpen, setWeighOpen] = useState(false);
  const [now, setNow] = useState(() => new Date());
  const { state: browser, recheck } = useBrowserPush();
  // an expired pause stops showing: recompute "now" every minute and when the page gets focus
  useEffect(() => {
    const tick = () => setNow(new Date());
    const timer = setInterval(tick, 60_000);
    window.addEventListener("focus", tick);
    return () => {
      clearInterval(timer);
      window.removeEventListener("focus", tick);
    };
  }, []);

  const apply = (next: Settings) => {
    latest.current = next;
    setSettings(next);
  };

  /** One control = one PUT of the whole effective settings (with the UI language); a failure restores that control only. */
  function save(section: Section_, patch: Partial<Settings>) {
    const before = latest.current;
    apply({ ...before, ...patch, language: lang });
    setFailed(null);
    // #359 point 3: a save that starts while another is open puts all open ones into one overlap; an edit also makes a read that is out stale
    if (pending.current > 0) overlapped.current = true;
    readToken.current += 1;
    pending.current += 1;
    // ADR 0035 section 11.16: "Vragen over je dag" is sent only while a save that moved it is open, so no other save can undo a yes given on Energie
    const moves = patch.types !== undefined && patch.types.dayCheck !== before.types.dayCheck ? 1 : 0;
    dayCheckMoves.current += moves;
    const { types } = latest.current;
    putNotificationSettings({ ...latest.current, types: dayCheckMoves.current > 0 ? types : { ...types, dayCheck: undefined } }).then(
      (effective) => {
        pending.current -= 1;
        dayCheckMoves.current -= moves;
        // ADR 0031 A1: render the answer, not the optimistic state (only after the last of overlapping saves, so none flickers back)
        if (pending.current === 0 && isSettings(effective)) apply({ ...latest.current, ...effective });
        settled();
      },
      () => {
        pending.current -= 1;
        dayCheckMoves.current -= moves;
        const restore = Object.fromEntries(Object.keys(patch).map((k) => [k, before[k as keyof Settings]]));
        apply({ ...latest.current, ...restore });
        setFailed(section);
        // a failure that overlapped another save: what it restores may be older than what the other stored
        if (overlapped.current) rereadDue.current = true;
        settled();
      },
    );
  }

  /** When the last of the open saves has ended: the overlap is over; after a failure in it the settings are read once (the server is right). */
  function settled() {
    if (pending.current > 0 || pausing.current > 0) return;
    const due = rereadDue.current;
    overlapped.current = false;
    rereadDue.current = false;
    if (!due) return;
    const token = readToken.current;
    getNotificationSettings().then(
      (stored) => {
        // an edit (a save or a pause) made while the read was out wins: its own answer lands instead, and the read stays due until that edit has ended
        if (token !== readToken.current || pending.current > 0 || pausing.current > 0) {
          rereadDue.current = true;
          settled();
          return;
        }
        if (!isSettings(stored)) return;
        apply({ ...latest.current, ...stored });
      },
      () => undefined, // what shows stays
    );
  }

  async function pause(until: "morning" | "7d" | null, section: Section_) {
    setFailed(null);
    // a pause is an edit too: a read under way never lands over it
    readToken.current += 1;
    pausing.current += 1;
    try {
      const res = await postNotificationPause(until);
      if (isSettings(res)) apply({ ...latest.current, ...res });
    } catch {
      setFailed(section);
    } finally {
      pausing.current -= 1;
      settled();
    }
  }

  const thisDevice = browser?.subscribed && storedId !== null ? (devices.find((d) => d.id === storedId) ?? null) : null;
  const upsert = (device: NotificationDevice) => setDevices((list) => (list.some((d) => d.id === device.id) ? list.map((d) => (d.id === device.id ? device : d)) : [...list, device]));
  const subscribed = (device: NotificationDevice) => {
    storeDeviceId(device.id);
    setStoredId(device.id);
    upsert(device);
  };
  /** This browser's device left the list (removed, or gone): its subscription and the remembered id go too. */
  function dropped(id: number) {
    setDevices((list) => list.filter((d) => d.id !== id));
    if (id === storedId) {
      storeDeviceId(null);
      setStoredId(null);
      void unsubscribeBrowser().then(recheck);
    }
  }

  /** A test said 404/410: the device leaves the list and the sentence stays under it. */
  function gone(id: number) {
    dropped(id);
    setNotice(n("notify.test.gone"));
  }

  // ADR 0033 section 9: the types the server lists in `hidden` are not drawn (no gap, no greyed row); their values stay stored
  const hidden: NotificationType[] = Array.isArray(settings.hidden) ? settings.hidden : [];
  // E52: the Details line names only the kinds that are drawn (T1 Training binnengekomen, T5 Je week)
  const detailsKinds = ([["workout", "T1"], ["week", "T5"]] as const).filter(([key]) => !hidden.includes(key)).map(([, code]) => n(`notify.type.${code}`));
  const paused = isPaused(settings.pausedUntil, now);
  const enabledDevices = devices.filter((d) => d.enabled).length;
  const resumeAt = settings.pausedUntil ? whenText(new Date(settings.pausedUntil), now, lang, locale) : "";
  const err = (s: Section_) =>
    failed === s ? (
      <p role="alert" className="nf-err">
        {w("action.notSaved")}
      </p>
    ) : null;

  let status: ReactNode;
  if (!settings.enabled) {
    status = (
      <>
        <p className="settingsStatusLine">{n("notify.status.off")}</p>
        <button type="button" className="wk-textbtn nf-plain" onClick={() => save("status", { enabled: true })}>
          {n("notify.allOn")}
        </button>
      </>
    );
  } else if (paused) {
    status = (
      <>
        <p className="settingsStatusLine">{n("notify.status.paused", { when: resumeAt })}</p>
        <button type="button" className="wk-textbtn nf-plain" onClick={() => void pause(null, "status")}>
          {n("notify.resume")}
        </button>
      </>
    );
  } else {
    status = (
      <p className="settingsStatusLine">
        {enabledDevices === 0 ? n("notify.status.none") : enabledDevices === 1 ? n("notify.status.on.one") : n("notify.status.on.other", { n: enabledDevices })}
      </p>
    );
  }

  const cadence: WeighCadence = settings.weighCadence; // the single source for T2; types.weighIn is derived and never written
  // turning T2 on from Uit: the server's suggestion comes first (D79: a HOLD user gets Elke 2 weken)
  const cadenceOrder: WeighCadence[] = cadence === "OFF" ? [settings.suggestedWeighCadence, ...CADENCES.filter((c) => c !== settings.suggestedWeighCadence)] : CADENCES;
  // ADR 0031 A6 / D80: with weigh days the T2 page is "Op je weegdagen" | "Uit" (the cadence is not shown); older servers send no weighDays
  const weighDays = settings.weighDays;
  const plan = weighDays !== undefined && weighDays.length > 0;
  const planDays = weighDays ?? [];
  const weighValue =
    cadence === "OFF"
      ? n("notify.weigh.OFF")
      : plan
        ? v("notify.weigh.value.plan", { days: daysText(f, planDays.map(isoToWeekday)) })
        : n("notify.weigh.value", { cadence: n(`notify.weigh.${cadence}`) });
  const planChoice: PlanChoice = cadence === "OFF" ? "OFF" : "PLAN";
  // "Op je weegdagen" writes the stored cadence when it is not OFF, else the suggestion; clearing the days brings the cadence back
  const choosePlan = (choice: PlanChoice) => {
    if (choice === planChoice) return;
    save("types", { weighCadence: choice === "OFF" ? "OFF" : settings.suggestedWeighCadence });
  };
  const morning = whenText(nextQuietEnd(settings.quietTo, now), now, lang, locale);
  const week = whenText(new Date(now.getTime() + 7 * 86_400_000), now, lang, locale);
  const quietChange = (key: "quietFrom" | "quietTo", value: string) => {
    if (QUIET_TIME.test(value)) save("quiet", { [key]: value });
  };

  return (
    <div className="nf-page" data-state="ready">
      <div className="nf-status">
        {status}
        {err("status")}
      </div>

      <ThisDevice browser={browser} device={thisDevice} dailyCap={settings.dailyCap} recheck={recheck} onSubscribed={subscribed} onChanged={upsert} onGone={gone} />

      <Devices devices={devices} thisId={thisDevice?.id ?? null} notice={notice} onChanged={upsert} onRemoved={dropped} onGone={gone} />

      <Section title={n("notify.types.title")}>
        <div className="nf-rows">
          {TYPE_ROWS.slice(0, 1)
            .filter(([key]) => !hidden.includes(key))
            .map(([key, code]) => (
              <Toggle key={key} label={n(`notify.type.${code}`)} sub={n(`notify.type.${code}.sub`)} checked={settings.types[key]} onChange={(on) => save("types", { types: { ...settings.types, [key]: on } })} />
            ))}
          {!hidden.includes("weighIn") && (
          <div className="nf-weigh">
            <button type="button" className="nf-weighrow" aria-expanded={weighOpen} onClick={() => setWeighOpen(!weighOpen)}>
              <span className="nf-toggle-text">
                <span className="nf-toggle-h">{n("notify.type.T2")}</span>
                <span className="nf-sub">{plan ? v("notify.type.T2.sub.plan") : n("notify.type.T2.sub")}</span>
              </span>
              <span className="st-val">
                {weighValue}
                <Chevron />
              </span>
            </button>
            {weighOpen && (
              <div className="nf-devpanel">
                {plan ? (
                  <div className="cs-field">
                    <label htmlFor="nf-cadence">{n("notify.type.T2")}</label>
                    <select id="nf-cadence" value={planChoice} onChange={(e) => choosePlan(e.target.value as PlanChoice)}>
                      <option value="PLAN">{v("notify.weigh.PLAN")}</option>
                      <option value="OFF">{n("notify.weigh.OFF")}</option>
                    </select>
                  </div>
                ) : (
                  <div className="cs-field">
                    <label htmlFor="nf-cadence">{n("notify.weigh.often")}</label>
                    <select
                      id="nf-cadence"
                      value={cadence}
                      onChange={(e) => {
                        save("types", { weighCadence: e.target.value as WeighCadence });
                      }}
                    >
                      {cadenceOrder.map((c) => (
                        <option key={c} value={c}>
                          {n(`notify.weigh.${c}`)}
                        </option>
                      ))}
                    </select>
                  </div>
                )}
                {weighDays !== undefined && (
                  <Link className="fd-door nf-weighdoor" href={WEIGH_DOOR}>
                    <b>{v("profile.weighDays")}</b>
                    <span>{weighDaysText(v, f, planDays)}</span>
                    <Chevron />
                  </Link>
                )}
                <p className="nf-foot">{plan ? `${v("notify.weigh.planNote")} ${n("notify.weigh.note")}` : n("notify.weigh.note")}</p>
              </div>
            )}
          </div>
          )}
          {TYPE_ROWS.slice(1)
            .filter(([key]) => !hidden.includes(key))
            .map(([key, code]) => (
              <Toggle key={key} label={n(`notify.type.${code}`)} sub={n(`notify.type.${code}.sub`)} checked={settings.types[key]} onChange={(on) => save("types", { types: { ...settings.types, [key]: on } })} />
            ))}
          {!hidden.includes("energyLow") && (
            <Toggle
              label={energy.words["notify.type.energyLow"]}
              sub={energy.words["notify.type.energyLow.sub"]}
              checked={settings.types.energyLow ?? false}
              onChange={(on) => save("types", { types: { ...settings.types, energyLow: on } })}
            />
          )}
          {/* ADR 0035 section 11.8: the evening reminder of the daily check, directly under "Lage energie"; only when the answer holds its time and the page may show it */}
          {settings.dayCheckAt !== undefined && !hidden.includes("dayCheck") && (
            <Toggle
              label={batteries.words["notify.type.dayCheck"]}
              sub={fill(batteries.words["notify.type.dayCheck.sub"], { time: settings.dayCheckAt })}
              checked={settings.types.dayCheck ?? false}
              onChange={(on) => save("types", { types: { ...settings.types, dayCheck: on } })}
            />
          )}
        </div>
        {/* E52: where a hidden kind comes back: a function that is off, or no Garmin key; only when something is hidden */}
        {(hidden.includes("weighIn") || hidden.includes("week")) && <p className="nf-foot">{onboarding.words["fn.notify.hidden"]}</p>}
        {(hidden.includes("workout") || hidden.includes("garmin")) && <p className="nf-foot">{onboarding.words["fn.notify.hidden.garmin"]}</p>}
        {err("types")}
      </Section>

      <Section title={n("notify.quiet.title")}>
        <div className="nf-quiet">
          <div className="cs-field">
            <label htmlFor="nf-from">{n("notify.quiet.from")}</label>
            <input id="nf-from" type="time" step={900} value={settings.quietFrom} onChange={(e) => quietChange("quietFrom", e.target.value)} />
          </div>
          <div className="cs-field">
            <label htmlFor="nf-to">{n("notify.quiet.to")}</label>
            <input id="nf-to" type="time" step={900} value={settings.quietTo} onChange={(e) => quietChange("quietTo", e.target.value)} />
          </div>
        </div>
        <p className="nf-foot">{settings.quietFrom === settings.quietTo ? n("notify.quiet.none") : n("notify.quiet.note")}</p>
        {paused ? (
          <div className="nf-pause">
            <p>{n("notify.status.paused", { when: resumeAt })}</p>
            <button type="button" className="wk-textbtn nf-plain" onClick={() => void pause(null, "quiet")}>
              {n("notify.resume")}
            </button>
          </div>
        ) : (
          <div className="nf-pause">
            <button type="button" className="st-row nf-pauserow" onClick={() => void pause("morning", "quiet")}>
              <span className="nf-devtext">
                <span className="nf-act">{n("notify.pause.morning")}</span>
                <span className="nf-sub">{n("notify.pause.until", { when: morning })}</span>
              </span>
            </button>
            <button type="button" className="st-row nf-pauserow" onClick={() => void pause("7d", "quiet")}>
              <span className="nf-devtext">
                <span className="nf-act">{n("notify.pause.week")}</span>
                <span className="nf-sub">{n("notify.pause.until", { when: week })}</span>
              </span>
            </button>
          </div>
        )}
        {err("quiet")}
      </Section>

      <Section title={n("notify.cap.title")}>
        <Segmented
          legend={n("notify.cap.title")}
          hideLegend
          name="nf-cap"
          value={String(settings.dailyCap)}
          onChange={(v) => save("cap", { dailyCap: Number(v) })}
          options={["1", "2", "3"].map((v) => ({ value: v, label: v }))}
        />
        <p className="nf-foot">{n("notify.cap.note")}</p>
        {err("cap")}
      </Section>

      <Section title={n("notify.details.title")}>
        {detailsKinds.length > 0 && (
          <Toggle label={n("notify.details.toggle")} sub={fill(onboarding.words["fn.notify.details"], { list: joinList(detailsKinds, onboarding.words["list.and"]) })} checked={settings.details} onChange={(on) => save("details", { details: on })} />
        )}
        <p className="nf-foot">{n("notify.details.never")}</p>
        {err("details")}
      </Section>

      <p className="nf-foot nf-privacy">{n("notify.privacy")}</p>
      <button type="button" className="ui-btn2 nf-alloff" onClick={() => save("end", { enabled: !settings.enabled })}>
        {settings.enabled ? n("notify.allOff") : n("notify.allOn")}
      </button>
      {err("end")}
    </div>
  );
}
