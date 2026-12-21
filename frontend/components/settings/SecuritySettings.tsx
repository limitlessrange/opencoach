"use client";

import { useSyncExternalStore } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Section } from "@/components/ui/Section";
import { useKeyedRead } from "@/components/useKeyedRead";
import { getSecurity, httpsState, pageHref, type Security, type SecurityItem, type SecurityState } from "@/lib/admin";
import { ApiError } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { DASH, formatDateTime } from "@/lib/format";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import "./security.css";

const nothing = () => () => {};
/** The address the page was opened at, read after mount (null while rendering on the server and on the first pass). */
const noHref = () => null;

/**
 * The shape beside the state word, so a state reads at a glance in grey as well (design review BL-249): OK a tick,
 * ACT a filled disc with "!", UNKNOWN a dashed ring with "?", NOT_AVAILABLE a ring with a dash. The word carries the
 * meaning for screen readers; the mark is hidden from them.
 */
function StateMark({ flag }: { flag: string }) {
  return (
    <svg className="sec-mark" viewBox="0 0 20 20" width="20" height="20" aria-hidden="true" focusable="false">
      {flag === "OK" && (
        <>
          <circle cx="10" cy="10" r="8.75" className="sec-ring" />
          <path d="M6 10.4l2.6 2.6L14 7.6" className="sec-line" />
        </>
      )}
      {flag === "ACT" && (
        <>
          <circle cx="10" cy="10" r="9.5" className="sec-disc" />
          <path d="M10 5.2v6" className="sec-cut" />
          <circle cx="10" cy="14.6" r="1.25" className="sec-cut-dot" />
        </>
      )}
      {flag === "UNKNOWN" && (
        <>
          <circle cx="10" cy="10" r="8.75" className="sec-ring sec-dashed" />
          <path d="M7.7 7.9a2.4 2.4 0 1 1 3.3 2.2c-.6.3-1 .8-1 1.5v.5" className="sec-line" />
          <circle cx="10" cy="14.6" r="1.1" className="sec-dot" />
        </>
      )}
      {flag === "NOT_AVAILABLE" && (
        <>
          <circle cx="10" cy="10" r="8.75" className="sec-ring" />
          <path d="M6.5 10h7" className="sec-line" />
        </>
      )}
    </svg>
  );
}

const fillIn = (text: string, vars: Record<string, string>) =>
  Object.entries(vars).reduce((s, [k, v]) => s.split(`{${k}}`).join(v), text);

/**
 * Instellingen > Beheer > Veiligheid (ADR 0046 section 1.5 and 5): what the server can see about its own safety, five
 * items in a fixed order. Read only; nothing is editable and nothing links elsewhere (the words name the document).
 */
export function SecuritySettings() {
  const t = useT();
  const s = t.admin.security;
  const { outcome, retry } = useKeyedRead<Security>("admin-security", getSecurity);
  const where = useSyncExternalStore(nothing, pageHref, noHref);
  const https = where === null ? null : httpsState(new URL(where));

  if (outcome === null || https === null) return <SettingsSkeleton rows={5} />;
  if ("ok" in outcome && outcome.ok === false) {
    const forbidden = outcome.error instanceof ApiError && outcome.error.status === 403 && outcome.error.code === "ADMIN_REQUIRED";
    return forbidden ? (
      <p className="cs-err" role="alert">
        {t.admin.err.ADMIN_REQUIRED}
      </p>
    ) : (
      <SettingsLoadError message={loadError(outcome.error, t.settings.somethingWrong)} onRetry={retry} />
    );
  }
  const data = outcome as Security;

  const word: Record<SecurityState | "NOT_AVAILABLE", string> = {
    OK: s.state.ok,
    ACT: s.state.act,
    UNKNOWN: s.state.unknown,
    NOT_AVAILABLE: s.state.notAvailable,
  };
  const when = formatDateTime(data.backup.lastAt) || DASH;
  const three = (i: SecurityItem, words: { ok: string; act: string; unknown: string }) =>
    i.unrecognised ? s.unknownState : words[i.state.toLowerCase() as "ok" | "act" | "unknown"];

  const items: { key: string; title: string; state: string | null; text: string; flag: string }[] = [
    { key: "https", title: s.https.title, state: word[https], text: three({ state: https, unrecognised: false }, s.https), flag: https },
    {
      key: "loginRole",
      title: s.loginRole.title,
      state: word[data.loginRole.state],
      text: three(data.loginRole, s.loginRole),
      flag: data.loginRole.state,
    },
    {
      key: "backup",
      title: s.backup.title,
      state: word[data.backup.state],
      text: fillIn(three(data.backup, s.backup), { date: when }),
      flag: data.backup.state,
    },
    {
      key: "secondFactor",
      title: s.secondFactor.title,
      state: word[data.secondFactor.state],
      text: data.secondFactor.unrecognised ? s.unknownState : fillIn(s.secondFactor.notAvailable, { n: data.secondFactor.admins === null ? DASH : String(data.secondFactor.admins) }),
      flag: data.secondFactor.state,
    },
    { key: "version", title: s.version.title, state: null, text: fillIn(s.version.text, { version: data.version ?? DASH }), flag: "INFO" },
  ];

  return (
    <div className="sec-page" data-state="ready">
      <p className="settingsHint sec-intro">{s.intro}</p>
      {items.map((x) => (
        <Section key={x.key} title={x.title} className={x.flag === "ACT" ? "sec-act" : undefined}>
          {x.state !== null && (
            <p className="sec-state" data-state={x.flag}>
              <StateMark flag={x.flag} />
              {x.state}
            </p>
          )}
          <p className="sec-text">{x.text}</p>
        </Section>
      ))}
    </div>
  );
}
