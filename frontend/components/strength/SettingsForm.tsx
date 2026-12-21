"use client";

import { useId, useState } from "react";
import { ApiError, deleteStrengthSettings, INVALID_SETTINGS, putStrengthSettings, type StrengthExercise, type StrengthSettingsSource } from "@/lib/api";
import { settingsToForm, validateSettings, type SettingsErrors, type SettingsForm } from "@/lib/strength";
import { useT } from "@/components/i18n/LangProvider";

const FIELDS = ["repLow", "repHigh", "sets", "stepKg"] as const;

/**
 * ADR 0015 section 5/6: repLow, repHigh, sets, stepKg for one exercise, with `settings.source` shown. Save = PUT, the
 * reset = DELETE ("Terug naar workout/standaard"). The bounds are checked here with the ADR's messages before any call;
 * the server stays the authority (INVALID_SETTINGS comes back as one line).
 */
export function SettingsForm({ exercise, onChanged }: { exercise: StrengthExercise; onChanged: (e: StrengthExercise) => void }) {
  const { strength: t } = useT();
  const id = useId();
  const { settings } = exercise;
  const [form, setForm] = useState<SettingsForm>(() => settingsToForm(settings));
  const [errors, setErrors] = useState<SettingsErrors>({});
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: "saved" | "failed"; text: string } | null>(null);

  const change = (field: (typeof FIELDS)[number], value: string) => {
    setForm((f) => ({ ...f, [field]: value }));
    setMessage(null);
  };

  async function run(call: () => Promise<StrengthExercise>) {
    setBusy(true);
    setMessage(null);
    try {
      const next = await call();
      setForm(settingsToForm(next.settings));
      setErrors({});
      setMessage({ kind: "saved", text: t.settings.saved });
      onChanged(next);
    } catch (e) {
      const invalid = e instanceof ApiError && e.code === INVALID_SETTINGS;
      setMessage({ kind: "failed", text: invalid ? t.settings.invalid : t.settings.notSaved });
    } finally {
      setBusy(false);
    }
  }

  function save(e: React.FormEvent) {
    e.preventDefault();
    if (busy) return;
    const { value, errors: found } = validateSettings(form);
    setErrors(found);
    if (value === null) return;
    void run(() => putStrengthSettings(exercise.exerciseKey, value));
  }

  const source: StrengthSettingsSource = settings.source;
  const labels: Record<(typeof FIELDS)[number], string> = { repLow: t.settings.repLow, repHigh: t.settings.repHigh, sets: t.settings.sets, stepKg: t.settings.stepKg };
  return (
    <section className="v3-panel v3-card kr-settings" aria-labelledby={`${id}-h`}>
      <h2 className="v4-card-h" id={`${id}-h`}>
        {t.settings.title}
      </h2>
      <p className="ui-sub kr-source">
        {t.settings.sourceLabel}: <b>{t.settings.source[source]}</b>
      </p>
      <form onSubmit={save} noValidate>
        <div className="kr-fields">
          {FIELDS.map((f) => (
            <label key={f} className="kr-field">
              <span>{labels[f]}</span>
              <input
                type="text"
                inputMode={f === "stepKg" ? "decimal" : "numeric"}
                value={form[f]}
                aria-invalid={errors[f] ? true : undefined}
                aria-describedby={errors[f] ? `${id}-${f}` : undefined}
                onChange={(e) => change(f, e.target.value)}
              />
            </label>
          ))}
        </div>
        {FIELDS.filter((f) => errors[f]).map((f) => (
          <p key={f} id={`${id}-${f}`} className="answerError kr-err" role="alert">
            {t.settings.errors[f]}
          </p>
        ))}
        <p className="ui-sub">{t.settings.help}</p>
        <div className="kr-actions">
          <button type="submit" className="kr-save" disabled={busy}>
            {busy ? t.settings.saving : t.settings.save}
          </button>
          {source === "SAVED" && (
            <button type="button" className="kr-reset" disabled={busy} onClick={() => void run(() => deleteStrengthSettings(exercise.exerciseKey))}>
              {t.settings.reset}
            </button>
          )}
        </div>
        <p className="v4-saved kr-msg" role="status">
          {message?.text}
        </p>
      </form>
    </section>
  );
}
