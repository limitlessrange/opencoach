"use client";

import { useState, type FormEvent } from "react";
import { useKeyedRead } from "@/components/useKeyedRead";
import { useW } from "@/components/week/useW";
import { ApiError, ENV_MANAGED, getAdminSetup, INVALID_URL, isDemoRefusal, putAdminMealie } from "@/lib/api";
import "@/components/week/week.css";
import "./coach-settings.css";
import "@/components/setup/setup.css";

/**
 * The admin's one server-wide Mealie address (R15.3/R16.3; PUT /api/admin/mealie), shared by the first-time setup (embedded
 * as the MEALIE_SERVER step) and Settings (ADR 0028 section 5). Same words, validation and error lines as the app's
 * "mealie-server" page: INVALID_URL under the field, ENV_MANAGED turns it read-only, anything else "Niet opgeslagen."
 * Empty = no default address. `loadErrorLine` (Settings): a failed read says so with a retry instead of drawing nothing.
 */
export function MealieServerForm({ onSaved, onAttempt, loadErrorLine = false }: { onSaved: () => void; onAttempt?: () => void; loadErrorLine?: boolean }) {
  const { w, x, t } = useW();
  const read = useKeyedRead("admin-setup", getAdminSetup);
  const [address, setAddress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [env, setEnv] = useState(false);
  const [busy, setBusy] = useState(false);
  const [generic, setGeneric] = useState<boolean | "demo">(false); // "demo": ADR 0044 D12
  const outcome = read.outcome;
  const failed = outcome !== null && typeof outcome === "object" && "ok" in outcome && (outcome as { ok: unknown }).ok === false;
  if (outcome === null) return <div className="ui-skel su-skel" data-state="loading" />;
  if (failed) {
    if (!loadErrorLine) return null;
    return (
      <div className="cs-form su-form">
        <p className="cs-err" role="alert">
          {w("settings.loadError")}
        </p>
        <div className="cs-row su-row">
          <button type="button" className="wk-outline" onClick={read.retry}>
            {w("chat.retry")}
          </button>
        </div>
      </div>
    );
  }
  const setup = outcome as { mealie: { defaultUrl: string | null; managedBy: "ENV" | "UI" | null } };
  const managedEnv = env || setup.mealie.managedBy === "ENV";
  if (managedEnv) {
    return (
      <p className="cs-hint">
        {setup.mealie.defaultUrl ? `${setup.mealie.defaultUrl} · ` : ""}
        {w("model.env")}
      </p>
    );
  }
  const value = address ?? setup.mealie.defaultUrl ?? "";

  async function save(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    onAttempt?.();
    setError(null);
    setGeneric(false);
    try {
      await putAdminMealie(value.trim() === "" ? null : value.trim());
      onSaved();
    } catch (err) {
      const code = err instanceof ApiError ? err.code : null;
      if (code === INVALID_URL) setError(w("error.INVALID_URL.mealie"));
      else if (code === ENV_MANAGED) setEnv(true);
      else setGeneric(isDemoRefusal(err) ? "demo" : true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className="cs-form su-form" onSubmit={(e) => void save(e)}>
      <div className="cs-field">
        <label htmlFor="su-mealie">{w("settings.mealieUrl")}</label>
        <input id="su-mealie" value={value} spellCheck={false} aria-invalid={error ? true : undefined} aria-describedby={error ? "su-mealie-err" : undefined} onChange={(e) => setAddress(e.target.value)} />
        {error && (
          <p className="cs-err" id="su-mealie-err" role="alert">
            {error}
          </p>
        )}
      </div>
      {generic && (
        <p className="cs-err" role="alert">
          {generic === "demo" ? t.auth.demo.readOnly : w("action.notSaved")}
        </p>
      )}
      <div className="cs-row su-row">
        <button type="submit" className="wk-outline" disabled={busy}>
          {x.save}
        </button>
      </div>
    </form>
  );
}
