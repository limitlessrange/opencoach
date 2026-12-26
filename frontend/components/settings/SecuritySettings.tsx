"use client";

import { Section } from "@/components/ui/Section";
import { useKeyedRead } from "@/components/useKeyedRead";
import { useW } from "@/components/week/useW";
import {
  GUIDE_ANCHOR,
  GUIDE_URL,
  getSecurity,
  securityVerdict,
  type GuideKey,
  type Security,
  type SecurityItem,
  type SecurityState,
} from "@/lib/admin";
import { NBSP } from "@/lib/allSpotsRow";
import { ApiError } from "@/lib/api";
import { loadError } from "@/lib/errors";
import { DASH, formatDateTime } from "@/lib/format";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import { useHttpsState } from "./useHttpsState";
import "./security.css";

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
 * items in a fixed order. Read only; nothing is editable. An overview line says how many items need action; the guides
 * (section 5, #42 #44) are links to the public README, in a new tab, one under the text they belong to.
 */
export function SecuritySettings() {
  const { t, w } = useW();
  const s = t.admin.security;
  const { outcome, retry } = useKeyedRead<Security>("admin-security", getSecurity);
  const https = useHttpsState();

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

  // ADR 0049 section 3.2: OK and ACT say how many admins there are (and how many lack the step); an older server keeps its words.
  const count = (n: number | null) => (n === null ? DASH : String(n));
  const secondFactorText = (sf: Security["secondFactor"]) => {
    if (sf.state === "OK") return fillIn(s.secondFactor.ok, { n: count(sf.admins) });
    if (sf.state === "ACT") return fillIn(s.secondFactor.act, { n: count(sf.admins), without: count(sf.adminsWithout) });
    return fillIn(s.secondFactor.notAvailable, { n: count(sf.admins) });
  };

  // A guide link only where the state is one the client knows and the guide helps: ACT (https), ACT or UNKNOWN (rights, backup).
  const helps = (i: SecurityItem, ...on: SecurityState[]) => !i.unrecognised && on.includes(i.state);
  const items: { key: string; title: string; state: string | null; text: string; flag: string; guide: GuideKey | null }[] = [
    {
      key: "https",
      title: s.https.title,
      state: word[https],
      text: three({ state: https, unrecognised: false }, s.https),
      flag: https,
      guide: https === "ACT" ? "https" : null,
    },
    {
      key: "loginRole",
      title: s.loginRole.title,
      state: word[data.loginRole.state],
      text: three(data.loginRole, s.loginRole),
      flag: data.loginRole.state,
      guide: helps(data.loginRole, "ACT", "UNKNOWN") ? "loginRole" : null,
    },
    {
      key: "backup",
      title: s.backup.title,
      state: word[data.backup.state],
      text: fillIn(three(data.backup, s.backup), { date: when }),
      flag: data.backup.state,
      guide: helps(data.backup, "ACT", "UNKNOWN") ? "backup" : null,
    },
    {
      key: "secondFactor",
      title: s.secondFactor.title,
      state: word[data.secondFactor.state],
      text: data.secondFactor.unrecognised ? s.unknownState : secondFactorText(data.secondFactor),
      flag: data.secondFactor.state,
      guide: null,
    },
    { key: "version", title: s.version.title, state: null, text: fillIn(s.version.text, { version: data.version ?? DASH }), flag: "INFO", guide: "version" },
  ];

  const verdict = securityVerdict(data, https);
  const summary = verdict.kind === "act" ? (verdict.n === 1 ? s.summary.actOne : fillIn(s.summary.act, { n: String(verdict.n) })) : verdict.kind === "unknown" ? s.summary.unknown : s.summary.ok;
  const guide = (key: GuideKey) => (
    <p className="sec-guide">
      <a href={GUIDE_URL + GUIDE_ANCHOR[key]} target="_blank" rel="noopener noreferrer">
        {s.guide[key] + NBSP /* the ↗ never stands alone on a line */}
        <span className="ui-sr">{w("model.keyLink.newTab")}</span>
        <span aria-hidden="true">↗</span>
      </a>
    </p>
  );

  return (
    <div className="sec-page" data-state="ready">
      <div className="sec-lead">
        <p className="settingsHint sec-intro">{s.intro}</p>
        {guide("disk")}
      </div>
      <p className="sec-summary">{summary}</p>
      {items.map((x) => (
        <Section key={x.key} title={x.title} className={x.flag === "ACT" ? "sec-act" : undefined}>
          {x.state !== null && (
            <p className="sec-state" data-state={x.flag}>
              <StateMark flag={x.flag} />
              {x.state}
            </p>
          )}
          <p className="sec-text">{x.text}</p>
          {x.guide && guide(x.guide)}
        </Section>
      ))}
    </div>
  );
}
