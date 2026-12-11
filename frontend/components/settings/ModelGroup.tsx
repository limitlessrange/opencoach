"use client";

import { useState, type FormEvent } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { Segmented } from "@/components/ui/Segmented";
import { ModelList } from "./ModelList";
import { useAdmin } from "@/components/week/useAdmin";
import { useW } from "@/components/week/useW";
import { useFunctions } from "@/lib/functions";
import {
  ApiError,
  COACH_KEY_REJECTED,
  COACH_UNREACHABLE,
  deleteCoachConnection,
  ENV_MANAGED,
  getCoachConnection,
  INVALID_URL,
  listCoachModels,
  putCoachConnection,
  SECRETS_KEY_MISSING,
  type CoachConnection,
  type Integrations,
} from "@/lib/api";
import { secretsMissingWords, updatedWhen } from "@/lib/planWeek";
import "@/components/week/week.css";
import "./coach-settings.css";

type Preset = "gemini" | "ollama" | "other";
/** R15.5: presets only fill the form, they have no server meaning. Claude is absent until its adapter exists. */
const PRESETS: Record<Preset, { baseUrl: string; model: string; name: string | null }> = {
  gemini: { baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/", model: "", name: "Google Gemini" },
  ollama: { baseUrl: "http://localhost:11434/v1/", model: "", name: null },
  other: { baseUrl: "", model: "", name: "" },
};
const PROVIDER = "openai-compatible";

/** R29.3: the stored key goes only to the same scheme/host/port it was stored for (an unparsable address is "different"). */
function sameOrigin(stored: string | null, typed: string): boolean {
  try {
    return stored !== null && new URL(stored).origin === new URL(typed.trim()).origin;
  } catch {
    return false;
  }
}

const presetOf =(c: CoachConnection): Preset => (c.baseUrl?.includes("generativelanguage.googleapis.com") ? "gemini" : c.baseUrl?.includes(":11434") ? "ollama" : "other");
export const isLinked = (c: CoachConnection | null): boolean => c !== null && c.provider !== "none";

/**
 * Settings > Coach > Taalmodel (ADR 0021 R16, design 10.1): each user links their own model. Rows in read mode, the form on
 * tap, the disconnect last behind an inline confirm. The API key is write-only: a password field, never prefilled, cleared
 * after every attempt. `managedBy: ENV` (the owner) is read-only with one foot line.
 */
export function ModelGroup({
  connection,
  onChanged,
  open,
  onOpenChange,
  secretsReason,
}: {
  connection: CoachConnection;
  onChanged: (c: CoachConnection) => void;
  /** Controlled by the page: one form at a time (two open forms = two ink "Opslaan", D6). */
  open: boolean;
  onOpenChange: (open: boolean) => void;
  secretsReason?: Integrations["secretsReason"];
}) {
  const { w, x } = useW();
  const admin = useAdmin();
  const linked = isLinked(connection);
  const env = connection.managedBy === "ENV";
  const setOpen = onOpenChange;
  const [preset, setPreset] = useState<Preset>("gemini");
  const [url, setUrl] = useState("");
  const [model, setModel] = useState("");
  const [name, setName] = useState("");
  const [key, setKey] = useState("");
  const [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState<{ url?: string; model?: string; key?: string }>({});
  const [line, setLine] = useState<string | null>(null);
  const [generic, setGeneric] = useState(false);
  const [done, setDone] = useState(false);
  // R34: the provider's model list. Keyed by what the request was made for, so editing address/key/kind drops it (no effects).
  const [list, setList] = useState<{ sig: string; models: string[] } | null>(null);
  const [loadingModels, setLoadingModels] = useState(false);
  const [listOpen, setListOpenRaw] = useState(false);
  // R39.5: the backup model row has its own picker state on the same loaded list (one open at a time)
  const [fallback, setFallback] = useState("");
  const [fbListOpen, setFbListOpen] = useState(false);
  const [fbOther, setFbOther] = useState(false);
  const setListOpen = (v: boolean) => {
    setListOpenRaw(v);
    if (v) setFbListOpen(false);
  };
  const [freeBy, setFreeBy] = useState<{ why: "other" | "failed"; sig: string; hint: boolean } | null>(null);
  // a counter instead of a copy of the key: every key edit (or clearing) drops the loaded list
  const [keyRev, setKeyRev] = useState(0);
  const editKey = (v: string) => {
    setKey(v);
    setKeyRev((r) => r + 1);
  };
  // The profile form closing this one from outside must not leave a key behind.
  if (!open && key !== "") editKey("");
  const sig = `${preset}|${url.trim()}|${keyRev}`;
  const models = list?.sig === sig ? list.models : null;
  const expanded = listOpen && models !== null;
  const fbExpanded = fbListOpen && models !== null;
  // R35: a failed load replaces the picker with the text box until the user edits Soort, Adres or the key (that is the retry).
  // The key cleared after a save attempt is not an edit, so only the typing handlers call retry().
  const retry = () => setFreeBy((f) => (f?.why === "failed" ? null : f));
  const where = `${preset}|${url.trim()}`;
  const free = freeBy !== null && (freeBy.why === "other" || freeBy.sig === where);
  const fbFree = fbOther || (freeBy?.why === "failed" && freeBy.sig === where);
  const failed = freeBy?.why === "failed" && freeBy.sig === where;
  const noModels = failed && freeBy.hint;
  // R35: only Gemini needs a key to list; a stored key counts only for the same scheme/host/port (R29.3). Ollama and Anders may try without.
  const keyKept = connection.apiKeySet && sameOrigin(connection.baseUrl, url);
  const keyFirst = preset === "gemini" && key === "" && !keyKept;

  function closeForm() {
    editKey(""); // the key lives in state only while the form is open
    setList(null);
    setListOpen(false);
    setFbListOpen(false);
    setOpen(false);
  }

  /** Opens the list of the Model row or (R39.5) of the backup row; one load serves both. */
  async function loadModels(target: "model" | "fallback" = "model") {
    const show = () => (target === "model" ? setListOpen(true) : (setListOpenRaw(false), setFbListOpen(true)));
    if (models) return show();
    const asked = sig;
    const askedWhere = where;
    setLoadingModels(true);
    setErrors({});
    setLine(null);
    setGeneric(false);
    try {
      if (url.trim() === "") throw new ApiError("no address", null, INVALID_URL);
      const { models: got } = await listCoachModels({ provider: PROVIDER, baseUrl: url.trim(), apiKey: key === "" ? null : key });
      if (got.length === 0) setFreeBy({ why: "failed", sig: askedWhere, hint: true });
      else {
        setFreeBy((f) => (f?.why === "failed" ? null : f)); // a retry that worked: the list is back
        setList({ sig: asked, models: got });
        show();
      }
    } catch (err) {
      const code = err instanceof ApiError ? err.code : null;
      const coded = code === INVALID_URL || code === "INVALID_FORMAT" || code === COACH_UNREACHABLE || code === COACH_KEY_REJECTED || code === SECRETS_KEY_MISSING;
      // a network failure or a code-less 5xx may never have reached the server: no "no models" claim, the generic line instead
      setFreeBy({ why: "failed", sig: askedWhere, hint: coded });
      if (code === INVALID_URL) setErrors({ url: w("error.INVALID_URL.model") });
      else if (code === "INVALID_FORMAT") setErrors({ key: w("model.keyRequired") });
      else if (code === COACH_UNREACHABLE) setErrors({ url: w("error.COACH_UNREACHABLE") });
      else if (code === COACH_KEY_REJECTED) setErrors({ key: w("error.COACH_KEY_REJECTED") });
      else if (code === SECRETS_KEY_MISSING) setLine(secretsMissingWords(w, secretsReason, admin));
      else if (code === ENV_MANAGED) {
        try {
          onChanged(await getCoachConnection());
        } catch {
          setGeneric(true);
        }
        closeForm();
      } else setGeneric(true);
    } finally {
      setLoadingModels(false);
    }
  }

  function openForm() {
    const p = linked ? presetOf(connection) : "gemini";
    setPreset(p);
    setUrl(linked ? (connection.baseUrl ?? "") : PRESETS.gemini.baseUrl);
    setModel(linked ? (connection.model ?? "") : "");
    setName(linked ? (connection.providerName ?? "") : PRESETS.gemini.name ?? "");
    setFallback(linked ? (connection.fallbackModel ?? "") : "");
    setFbOther(false);
    editKey("");
    setErrors({});
    setLine(null);
    setGeneric(false);
    setDone(false);
    setList(null);
    setListOpen(false);
    setFbListOpen(false);
    setFreeBy(null);
    setOpen(true);
  }

  function choose(p: Preset) {
    setListOpen(false);
    setFbListOpen(false);
    setFbOther(false);
    setFreeBy(null);
    // R39 review: a backup name belongs to the old server; on another provider it would be rejected at every busy moment.
    if (p !== preset) setFallback("");
    setPreset(p);
    setUrl(PRESETS[p].baseUrl);
    setName(PRESETS[p].name ?? "");
  }

  const providerName = (c: CoachConnection) => c.providerName ?? w("provider.unknown");
  const providerLabel = (p: Preset) => w(`model.preset.${p}`);

  async function save(e: FormEvent) {
    e.preventDefault();
    const found: typeof errors = {};
    if (url.trim() === "") found.url = w("error.INVALID_URL.model");
    if (model.trim() === "") found.model = w("model.required");
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    setBusy(true);
    setLine(null);
    setGeneric(false);
    try {
      const saved = await putCoachConnection({
        provider: PROVIDER,
        baseUrl: url.trim(),
        model: model.trim(),
        fallbackModel: fallback.trim() === "" ? null : fallback.trim(), // R39: null = none
        providerName: preset === "other" ? name.trim() || null : preset === "gemini" ? PRESETS.gemini.name : providerLabel("ollama"),
        apiKey: key === "" ? null : key, // null = keep the stored key
        // an unlinked connection may carry null for this flag; the new link then says false instead of echoing null
        structuredOutput: linked ? connection.structuredOutput === true : false,
      });
      onChanged(saved);
      closeForm();
      setDone(true);
    } catch (err) {
      const code = err instanceof ApiError ? err.code : null;
      if (code === INVALID_URL) setErrors({ url: w("error.INVALID_URL.model") });
      else if (code === COACH_UNREACHABLE) setErrors({ url: w("error.COACH_UNREACHABLE") });
      else if (code === COACH_KEY_REJECTED) setErrors({ key: w("error.COACH_KEY_REJECTED") });
      else if (code === SECRETS_KEY_MISSING) setLine(secretsMissingWords(w, secretsReason, admin));
      else if (code === ENV_MANAGED) {
        try {
          onChanged(await getCoachConnection());
        } catch {
          setGeneric(true);
        }
        closeForm();
      } else setGeneric(true);
    } finally {
      editKey(""); // write-only: gone after every attempt
      setBusy(false);
    }
  }

  const check = connection.lastCheck;
  const statusText = !check
    ? "—"
    : check.ok
      ? w("model.ok", { time: updatedWhen(check.at) })
      : check.errorCode === COACH_KEY_REJECTED
        ? w("error.COACH_KEY_REJECTED")
        : w("error.COACH_UNREACHABLE");

  return (
    <section className="cs-group" aria-labelledby="cs-model-h" data-model={linked ? "linked" : "none"}>
      <h2 id="cs-model-h">{w("model.title")}</h2>
      {linked && (
        <dl className="cs-dl">
          <div>
            <dt>{w("model.model")}</dt>
            <dd>{[providerName(connection), connection.model].filter(Boolean).join(" · ")}</dd>
          </div>
          <div>
            <dt>{w("model.fallback")}</dt>
            <dd>{connection.fallbackModel || "—"}</dd>
          </div>
          <div>
            <dt>{w("model.status")}</dt>
            <dd>
              <span className="ls-status">
                <span className="ls-sq" aria-hidden="true">
                  {check?.ok ? "■" : "□"}
                </span>
                {statusText}
              </span>
            </dd>
          </div>
        </dl>
      )}
      {env && <p className="cs-hint">{w("model.env")}</p>}
      {done && (
        <p className="cs-hint" role="status">
          {w("model.saved")}
        </p>
      )}
      {!env &&
        (open ? (
          <form className="cs-form" onSubmit={(e) => void save(e)} aria-label={linked ? w("model.change") : w("model.connect")}>
            {/* W16: the settings segmented style of the Coach track right above, not a second control look */}
            <Segmented
              legend={w("model.kind")}
              className="cm-kind"
              name="cm-kind"
              value={preset}
              onChange={(v) => choose(v as Preset)}
              options={(["gemini", "ollama", "other"] as const).map((p) => ({ value: p, label: providerLabel(p) }))}
            />
            <div className="cs-field">
              <label htmlFor="cm-url">{w("model.url")}</label>
              <input id="cm-url" value={url} spellCheck={false} aria-invalid={errors.url ? true : undefined} aria-describedby={errors.url ? "cm-url-err" : undefined} onChange={(e) => {
                setUrl(e.target.value);
                retry();
              }} />
              {errors.url && (
                <p className="cs-err" id="cm-url-err" role="alert">
                  {errors.url}
                </p>
              )}
            </div>
            {preset === "other" && (
              <div className="cs-field">
                <label htmlFor="cm-name">{w("model.name")}</label>
                <input id="cm-name" value={name} onChange={(e) => setName(e.target.value)} />
              </div>
            )}
            <div className="cs-field">
              <label htmlFor="cm-key">{w("model.key")}</label>
              <input id="cm-key" type="password" autoComplete="new-password" spellCheck={false} value={key} aria-describedby={errors.key ? "cm-key-err" : connection.apiKeySet ? "cm-key-hint" : undefined} aria-invalid={errors.key ? true : undefined} onChange={(e) => {
                  editKey(e.target.value);
                  retry();
                }} />
              {connection.apiKeySet && !errors.key && (
                <p className="cs-hint" id="cm-key-hint">
                  {w("model.keySet")}
                </p>
              )}
              {errors.key && (
                <p className="cs-err" id="cm-key-err" role="alert">
                  {errors.key}
                </p>
              )}
            </div>
            <div className="cs-field">
              <label htmlFor="cm-model">{w("model.model")}</label>
              {free ? (
                // D66: after "Ander model…" or a failed load the box IS the text input: one control per value
                <input
                  id="cm-model"
                  value={model}
                  spellCheck={false}
                  autoFocus={freeBy?.why === "other"}
                  aria-invalid={errors.model ? true : undefined}
                  aria-describedby={errors.model ? "cm-model-err" : noModels ? "cm-model-hint" : undefined}
                  onChange={(e) => setModel(e.target.value)}
                />
              ) : (
                <>
                  <button
                    id="cm-model"
                    type="button"
                    className="cm-pick"
                    aria-haspopup="listbox"
                    aria-expanded={expanded}
                    disabled={keyFirst || loadingModels}
                    data-invalid={errors.model ? "" : undefined}
                    aria-describedby={errors.model ? "cm-model-err" : keyFirst ? "cm-model-hint" : undefined}
                    onClick={() => (expanded ? setListOpen(false) : void loadModels())}
                  >
                    <span>{loadingModels ? w("model.loadingModels") : model || w("model.pick")}</span>
                    <span className="wk-chevd" aria-hidden="true" data-open={expanded ? "" : undefined}>
                      <Chevron />
                    </span>
                  </button>
                  {expanded && (
                    <ModelList
                      models={models ?? []}
                      current={model}
                      onPick={(m) => {
                        setModel(m);
                        setListOpen(false);
                      }}
                      onOther={(searched) => {
                        if (searched !== "") setModel(searched); // D66: the search text becomes the start of the name
                        setListOpen(false);
                        setFreeBy({ why: "other", sig: where, hint: false });
                      }}
                      onClose={() => setListOpen(false)}
                    />
                  )}
                </>
              )}
              {keyFirst && !free && (
                <p className="cs-hint" id="cm-model-hint">
                  {w("model.keyFirst")}
                </p>
              )}
              {noModels && (
                <p className="cs-hint" id="cm-model-hint">
                  {w("model.noModels")}
                </p>
              )}
              {errors.model && (
                <p className="cs-err" id="cm-model-err" role="alert">
                  {errors.model}
                </p>
              )}
            </div>
            <div className="cs-field">
              <label htmlFor="cm-fallback">{w("model.fallback")}</label>
              {fbFree ? (
                <input
                  id="cm-fallback"
                  value={fallback}
                  spellCheck={false}
                  autoFocus={fbOther}
                  aria-describedby="cm-fallback-hint"
                  onChange={(e) => setFallback(e.target.value)}
                />
              ) : (
                <>
                  <button
                    id="cm-fallback"
                    type="button"
                    className="cm-pick"
                    aria-haspopup="listbox"
                    aria-expanded={fbExpanded}
                    disabled={keyFirst || loadingModels}
                    aria-describedby="cm-fallback-hint"
                    onClick={() => (fbExpanded ? setFbListOpen(false) : void loadModels("fallback"))}
                  >
                    <span>{fallback || w("model.fallbackNone")}</span>
                    <span className="wk-chevd" aria-hidden="true" data-open={fbExpanded ? "" : undefined}>
                      <Chevron />
                    </span>
                  </button>
                  {fbExpanded && (
                    <ModelList
                      models={models ?? []}
                      current={fallback}
                      noneLabel={w("model.fallbackNone")}
                      label={w("model.fallback")}
                      onPick={(m) => {
                        setFallback(m);
                        setFbListOpen(false);
                      }}
                      onOther={(searched) => {
                        if (searched !== "") setFallback(searched);
                        setFbListOpen(false);
                        setFbOther(true);
                      }}
                      onClose={() => setFbListOpen(false)}
                    />
                  )}
                </>
              )}
              <p className="cs-hint" id="cm-fallback-hint">
                {w("model.fallbackHint")}
              </p>
            </div>
            {line && (
              <p className="cs-err" role="alert">
                {line}
              </p>
            )}
            <div className="cs-row">
              <button type="button" className="ui-btn2" disabled={busy} onClick={closeForm}>
                {x.cancel}
              </button>
              <button type="submit" className="wk-primary" disabled={busy}>
                {x.save}
              </button>
            </div>
          </form>
        ) : (
          <button type="button" className="ls-open" aria-expanded={false} onClick={openForm}>
            {linked ? w("model.change") : w("model.connect")}
            <span className="wk-chevd" aria-hidden="true">
              <Chevron />
            </span>
          </button>
        ))}
      {generic && (
        <p className="cs-err" role="alert">
          {w("action.notSaved")}
        </p>
      )}
    </section>
  );
}

/**
 * "Taalmodel ontkoppelen" and its note: the destructive verb is the LAST group of the page (system 5), behind an inline
 * confirm (Annuleren first, outline verb). Hidden when nothing is linked or the server configuration owns the link.
 */
export function ModelUnlink({ connection, onChanged }: { connection: CoachConnection; onChanged: (c: CoachConnection) => void }) {
  const { w, x, t } = useW();
  const { flags } = useFunctions();
  // E50: with Weekplan off the note does not promise a plan
  const note = flags.week ? w("model.removeNote") : t.onboarding.words["model.removeNoteNoPlan"];
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  if (!isLinked(connection) || connection.managedBy === "ENV") return null;

  async function unlink() {
    setBusy(true);
    setFailed(false);
    try {
      await deleteCoachConnection();
      onChanged({ ...connection, provider: "none", baseUrl: null, model: null, fallbackModel: null, providerName: null, apiKeySet: false, managedBy: null, lastCheck: null });
      setConfirm(false);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="ls-danger" aria-label={w("model.remove")}>
      {confirm ? (
        <div className="ls-confirm" role="alertdialog" aria-label={w("model.remove")}>
          <p>{note}</p>
          <div className="cs-row">
            <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirm(false)}>
              {x.cancel}
            </button>
            <button type="button" className="wk-outline" disabled={busy} onClick={() => void unlink()}>
              {w("model.remove")}
            </button>
          </div>
        </div>
      ) : (
        <>
          <button type="button" className="wk-textbtn wk-flush ls-verb" onClick={() => setConfirm(true)}>
            {w("model.remove")}
          </button>
          <p className="cs-hint">{note}</p>
        </>
      )}
      {failed && (
        <p className="cs-err" role="alert">
          {w("action.notSaved")}
        </p>
      )}
    </section>
  );
}
