"use client";

import { useT } from "@/components/i18n/LangProvider";
import "./coach-settings.css";

/** Loading for the Week-and-coach settings pages: static `band` blocks at the final positions, never a lone line. */
export function SettingsSkeleton({ rows = 9 }: { rows?: number }) {
  const { status } = useT();
  return (
    <div className="cs-page" data-state="loading" aria-busy="true">
      <p role="status" className="ui-sr">
        {status.loading}
      </p>
      <div className="ui-skel cs-skel-track" />
      <div className="ui-skel cs-skel-head" />
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="ui-skel cs-skel-row" />
      ))}
    </div>
  );
}

/** The load error of these pages: `settings.loadError` and the shared "Probeer opnieuw". */
export function SettingsLoadError({ message, onRetry }: { message: string; onRetry: () => void }) {
  const { home } = useT();
  return (
    <div data-state="error" className="cs-page">
      <p className="cs-err" role="alert">
        {message}
      </p>
      <button type="button" className="wk-primary ch-retry" onClick={onRetry}>
        {home.retry}
      </button>
    </div>
  );
}
