"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { accountErrorText, download, exportUrl, requestExport } from "@/lib/account";
import { SettingsLoadError } from "./SettingsSkeleton";
import { useLoginRead } from "./useLoginOn";
import { SecondCodeField, useSecondCode } from "./useSecondCode";
import "@/components/auth/auth.css";
import "./own-data.css";

/**
 * Instellingen > Gegevens > Je gegevens downloaden (ADR 0049 section 1.4). The password is asked again, the server answers a ticket, and the
 * browser goes to it with a plain link click: the zip is streamed to disk by the browser, never read into memory here. The page stays;
 * the line says the download has started. The password is cleared after every attempt and with the page.
 */
export function ExportSettings() {
  const { account: t, second } = useT();
  const login = useLoginRead();
  const sc = useSecondCode();
  const [password, setPassword] = useState("");
  const [busy, setBusy] = useState(false);
  // A refused download comes back as /settings/downloaden?failed=<code> (ADR 0049 section 1.3): the line shows once, the mark leaves the address.
  // Only EXPORT_BUSY has a line of its own; any other value, known or not, says export.failed (the parameter is never echoed).
  const [line, setLine] = useState<{ kind: "ok" | "error"; text: string } | null>(() => {
    const code = typeof window === "undefined" ? null : new URLSearchParams(window.location.search).get("failed");
    return code === null ? null : { kind: "error", text: code === "EXPORT_BUSY" ? t.err.EXPORT_BUSY : t.export.failed };
  });
  const running = useRef(false); // a second tap in the same frame sends nothing

  useEffect(() => {
    const url = new URL(window.location.href);
    if (!url.searchParams.has("failed")) return;
    url.searchParams.delete("failed");
    window.history.replaceState(null, "", url.pathname + url.search + url.hash);
  }, []);

  if (login.state === "failed") return <SettingsLoadError message={accountErrorText(login.error, t)} onRetry={login.retry} />;
  if (login.state !== "on") return null; // login off (nothing to ask) or not known yet: nothing is drawn

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (running.current || password === "") return;
    const sent = sc.value();
    if (sent === "") {
      setLine({ kind: "error", text: second.empty }); // the field is open and empty: nothing is sent
      sc.focus();
      return;
    }
    running.current = true;
    setBusy(true);
    setLine(null);
    let keepPassword = false; // a refusal that only asks for the code keeps what was typed, so the person adds the code and taps again
    try {
      const ticket = await requestExport(password, sent);
      download.start(exportUrl(ticket));
      sc.reset();
      setLine({ kind: "ok", text: t.export.started });
    } catch (err) {
      const refusal = sc.refusal(err);
      keepPassword = refusal !== null;
      if (refusal !== "required") setLine({ kind: "error", text: refusal === "invalid" ? second.wrong : accountErrorText(err, t) });
      if (refusal === null) sc.clear();
    } finally {
      if (!keepPassword) setPassword("");
      running.current = false;
      setBusy(false);
    }
  }

  return (
    <div className="ui-panel">
      <form className="od-form" onSubmit={submit} aria-label={t.export.title}>
        <p className="od-text">{t.export.intro}</p>
        <p className="od-text od-note">{t.export.note}</p>
        <div className="auth-field">
          <label htmlFor="od-password">{t.password}</label>
          <input
            id="od-password"
            name="password"
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </div>
        <SecondCodeField sc={sc} id="od-code" />
        {line && (
          <p className={`auth-notice auth-notice-${line.kind} od-line`} role={line.kind === "error" ? "alert" : "status"}>
            {line.text}
          </p>
        )}
        <div className="od-actions">
          <button type="submit" className="ui-btn2" disabled={busy} aria-busy={busy || undefined}>
            {t.export.submit}
          </button>
        </div>
      </form>
    </div>
  );
}
