"use client";

import Link from "next/link";
import { useId, useState, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { useN } from "@/components/notify/useN";
import { Chevron } from "@/components/ui/Chevron";
import { Section } from "@/components/ui/Section";
import { useAdmin } from "@/components/week/useAdmin";
import { useQuiet } from "@/components/week/useQuiet";
import { useW } from "@/components/week/useW";
import { getFeedback, getIntegrations, getNotificationDevices, getNotificationSettings, getSetup } from "@/lib/api";
import { getSecurity, securityVerdict } from "@/lib/admin";
import { useDisplay } from "@/lib/display";
import { getRetention, rowValue } from "@/lib/retention";
import { useKeyedRead } from "@/components/useKeyedRead";
import { useFunctions } from "@/lib/functions";
import { isPaused, whenText } from "@/lib/notify";
import { fill } from "@/lib/planWords";
import { refreshRead } from "@/lib/refresh";
import { useHttpsState } from "./useHttpsState";
import { useLoginOn } from "./useLoginOn";
import "./coach-settings.css";

/** Coach and Koppelingen mount together and share one read of /api/integrations (review: no second request). */
const sharedIntegrations = () => refreshRead("settings-integrations", getIntegrations);

/**
 * ADR 0028 item 9: Instellingen as the app's root (SettingsScreen.kt): Account · Coach · Koppelingen · Gegevens · Taal ·
 * Beheer (admin only) · Over. Account and Taal are their own cards (their title IS the group word); Coach and Koppelingen
 * are groups of navigating rows; Gegevens and Beheer group the existing cards under the group word; Over is text.
 */

/** A group header over several existing cards (they keep their own labels): the app's group word, set apart in ink. */
export function SettingsGroup({ title, children }: { title: ReactNode; children: ReactNode }) {
  const id = useId();
  return (
    <section className="st-group" aria-labelledby={id}>
      <h2 id={id} className="st-group-h">
        {title}
      </h2>
      {children}
    </section>
  );
}

export function Row({ href, label, value, first = false }: { href: string; label: string; value: ReactNode; first?: boolean }) {
  return (
    <Link className={`st-row st-link${first ? " st-first" : ""}`} href={href}>
      <span>{label}</span>
      <span className="st-val">
        {value}
        <Chevron />
      </span>
    </Link>
  );
}

/**
 * Functies (ADR 0033 D93): one row in its own group directly after Account, "Functies · 3 van 4 aan ›". The value stays
 * empty until the shared read of /api/functions has answered (and after a failed one).
 */
export function FunctionsGroup() {
  const { onboarding, energy } = useT();
  const o = onboarding.words;
  const { view } = useFunctions();
  return (
    <Section title={o["settings.functions"]} flush>
      <Row
        first
        href="/settings/functies"
        label={o["settings.functions"]}
        value={view ? (view.countsFour ? fill(o["settings.functions.value"], { n: view.onCount }) : fill(energy.words["settings.functions.valueAll"], { n: view.onCountAll })) : null}
      />
    </Section>
  );
}

/** Weergave (ADR 0034 section 1): large text and the start screen, one row under Functies; the value is what is on. */
export function DisplayGroup() {
  const { energy } = useT();
  const e = energy.words;
  const { view } = useDisplay();
  return (
    <Section title={e["display.title"]} flush>
      <Row first href="/settings/weergave" label={e["display.title"]} value={view ? e[view.largeText ? "display.value.large" : "display.value.normal"] : null} />
    </Section>
  );
}

/** Coach: the Coach page (on / off / not linked) and the one-time "Aan de slag" door ("{done} van {total}" while open). */
export function CoachGroup() {
  const { w } = useW();
  const q = useQuiet("settings-integrations", sharedIntegrations);
  const setup = useQuiet("settings-setup", getSetup);
  const data = q.state === "ready" && q.data?.calendar ? q.data : null;
  const coach = data ? (!data.coach.available ? w("coach.unavailable") : data.coach.enabled ? w("coach.on") : w("coach.off")) : null;
  const steps = setup.state === "ready" && Array.isArray(setup.data?.steps) ? setup.data.steps : [];
  const done = steps.filter((s) => s.done).length;
  const progress = steps.length > 0 && done < steps.length ? w("setup.progress", { done, total: steps.length }) : null;
  return (
    <Section title={w("settings.coach")} flush>
      <Row first href="/settings/coach" label={w("settings.coach")} value={coach} />
      <Row href="/setup" label={w("setup.settingsRow")} value={progress} />
    </Section>
  );
}

/**
 * Meldingen (D79 section 1): one row, the Coach group's grammar. Value: Uit (everything off), "Stil tot {when}" (paused),
 * "Nog niet aan" (no enabled device), else Aan.
 */
export function NotifyGroup() {
  const { n, lang, locale } = useN();
  const settings = useQuiet("settings-notify", getNotificationSettings);
  const devices = useQuiet("settings-notify-devices", getNotificationDevices);
  const [now] = useState(() => new Date());
  let value: string | null = null;
  if (settings.state === "ready" && devices.state === "ready" && Array.isArray(devices.data) && settings.data && typeof settings.data.enabled === "boolean") {
    const s = settings.data;
    if (!s.enabled) value = n("notify.off");
    else if (isPaused(s.pausedUntil, now)) value = n("notify.root.paused", { when: whenText(new Date(s.pausedUntil as string), now, lang, locale) });
    else if (!devices.data.some((d) => d.enabled)) value = n("notify.root.none");
    else value = n("notify.on");
  }
  return (
    <Section title={n("notify.title")} flush>
      <Row first href="/settings/meldingen" label={n("notify.title")} value={value} />
    </Section>
  );
}

/** Koppelingen: Agenda's and Mealie (how many / linked or not); both open the Koppelingen page. */
export function LinksGroup() {
  const { w } = useW();
  const { settings } = useT();
  const q = useQuiet("settings-integrations", sharedIntegrations);
  const data = q.state === "ready" && q.data?.calendar ? q.data : null;
  const n = data?.calendar.feeds.length ?? 0;
  const calendars = data ? (n === 0 ? w("settings.linksValue.none") : n === 1 ? w("settings.linksValue.calendars.one") : w("settings.linksValue.calendars.other", { n })) : null;
  const mealie = data ? (data.mealie.configured ? settings.connection.states.CONNECTED : w("settings.linksValue.none")) : null;
  return (
    <Section title={w("settings.links")} flush>
      <Row first href="/settings/koppelingen" label={w("settings.calendar")} value={calendars} />
      <Row href="/settings/koppelingen" label={w("settings.mealie")} value={mealie} />
    </Section>
  );
}

/**
 * Gegevens: the sync and data cards and the Garmin key (the page passes them as children). Their first card is already
 * titled "Gegevens", so the group draws no second heading with the same word (review: one heading per name).
 */
export function DataGroup({ children }: { children: ReactNode }) {
  return (
    <>
      {children}
      <KeepRow />
      <ExportRow />
    </>
  );
}

/** "Hoe lang bewaren" (ADR 0049 section 2.6): above "Je gegevens downloaden", with login off too. The value stays empty while the read loads or after a failed one. */
function KeepRow() {
  const { keep } = useT();
  const { outcome } = useKeyedRead("settings-keep", getRetention);
  const value = outcome === null || "ok" in outcome ? null : rowValue(outcome, keep);
  return (
    <Section title={keep.title} flush>
      <Row first href="/settings/bewaren" label={keep.title} value={value} />
    </Section>
  );
}

/** "Je gegevens downloaden" (ADR 0049 section 1.4): one navigating row under Gegevens, only with login on (nothing to ask a password with otherwise). */
function ExportRow() {
  const { account } = useT();
  const on = useLoginOn();
  if (on !== true) return null;
  return (
    <Section title={account.export.title} flush>
      <Row first href="/settings/downloaden" label={account.export.title} value={null} />
    </Section>
  );
}

/** Beheer: admin only (the cards inside hide themselves too); nothing is drawn for anyone else. */
export function AdminGroup({ children }: { children: ReactNode }) {
  const admin = useAdmin();
  const { settings } = useT();
  if (!admin) return null;
  return <SettingsGroup title={settings.groups.admin}>{children}</SettingsGroup>;
}

/**
 * Veiligheid (ADR 0046 section 1.5 and 5): one navigating row in Beheer, directly below the users card (it sits inside
 * AdminGroup, so admin only). Its value is the page's own verdict (one more read when Beheer is drawn); while that loads,
 * or when it fails, the row has no value and still opens the page. Nothing announces it.
 */
export function SecurityRow() {
  const { admin } = useT();
  const s = admin.security;
  const q = useQuiet("settings-security", getSecurity);
  const https = useHttpsState();
  const verdict = q.state === "ready" && https !== null ? securityVerdict(q.data, https) : null;
  const value = verdict === null ? null : verdict.kind === "act" ? <strong className="st-act">{s.state.act}</strong> : verdict.kind === "unknown" ? s.state.unknown : s.state.ok;
  return (
    <Section title={s.title} flush>
      <Row first href="/settings/veiligheid" label={s.title} value={value} />
    </Section>
  );
}

/**
 * Feedback (ADR 0032 section 1, D88): one navigating row, directly above Over. Nothing is drawn while the read loads,
 * when it fails, or when the server says `available: false` (quiet: no error line here).
 */
export function FeedbackGroup() {
  const { feedback } = useT();
  const q = useQuiet("settings-feedback", getFeedback);
  if (q.state !== "ready" || !q.data?.available) return null;
  return (
    <Section title={feedback.words["feedback.group"]} flush>
      <Row first href="/settings/feedback" label={feedback.words["feedback.title"]} value={null} />
    </Section>
  );
}

/** Over: the typeface and its licence, and the privacy line (the app's About). */
export function AboutGroup() {
  const { settings } = useT();
  const g = settings.groups;
  return (
    <Section title={g.about}>
      <p className="st-about-row">
        <span>{g.font}</span>
        <span className="st-val">{g.fontLicence}</span>
      </p>
      <p className="st-note st-about-note">{g.fontCopyright}</p>
      <p className="st-about-privacy">{g.privacy}</p>
    </Section>
  );
}
