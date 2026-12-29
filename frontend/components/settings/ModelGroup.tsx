"use client";

import { useEffect, useState, type FormEvent } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { Segmented } from "@/components/ui/Segmented";
import { CostLines } from "./CostLines";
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
  estimateCoachCost,
  getCoachConnection,
  INVALID_URL,
  isDemoRefusal,
  listCoachModels,
  putCoachConnection,
  SECRETS_KEY_MISSING,
  type CoachConnection,
  type CoachCost,
  type Integrations,
} from "@/lib/api";
import { NBSP } from "@/lib/allSpotsRow";
import { parsePrices, priceText, unlinked } from "@/lib/coachCost";
import { secretsMissingWords, updatedWhen } from "@/lib/planWeek";
import "@/components/week/week.css";
import "./coach-settings.css";

type Preset = "gemini" | "perplexity" | "ollama" | "other";
/** R15.5/R48: presets only fill the form, they have no server meaning. Claude is absent until its adapter exists. */
const PRESETS: Record<Preset, { baseUrl: string; model: string; fallback: string; name: string | null }> = {
  gemini: { baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/", model: "", fallback: "", name: "Google Gemini" },
  perplexity: { baseUrl: "https://api.perplexity.ai/orchestrator/v1/", model: "google/gemini-3.5-flash-lite", fallback: "perplexity/glm-5.3-flash", name: "Perplexity" },
  ollama: { baseUrl: "http://localhost:11434/v1/", model: "", fallback: "", name: null },
  other: { baseUrl: "", model: "", fallback: "", name: "" },
};
const PRESET_ORDER = ["gemini", "perplexity", "ollama", "other"] as const;
const PERPLEXITY_CONSOLE = "https://console.perplexity.ai";
const ids = (...list: (string | null)[]): string | undefined => list.filter(Boolean).join(" ") || undefined;
const PROVIDER = "openai-compatible";
/** ADR 0043 section 7: the live estimate follows the last change of the form after this pause. */
const ESTIMATE_DELAY_MS = 400;
const priceOf = (c: CoachConnection): [string, string] => (c.price ? [priceText(c.price.inputUsdPerMillion), priceText(c.price.outputUsdPerMillion)] : ["", ""]);

/** R29.3: the stored key goes only to the same scheme/host/port it was stored for (an unparsable address is "different"). */
function sameOrigin(stored: string | null, typed: string): boolean {
  try {
    return stored !== null && new URL(stored).origin === new URL(typed.trim()).origin;
  } catch {
    return false;
  }
}

function hostOf(u: string | null): string | null {
  try {
    return u === null ? null : new URL(u).hostname;
  } catch {
    return null;
  }
}

const presetOf = (c: CoachConnection): Preset =>
  hostOf(c.baseUrl) === "api.perplexity.ai" ? "perplexity" : c.baseUrl?.includes("generativelanguage.googleapis.com") ? "gemini" : c.baseUrl?.includes(":11434") ? "ollama" : "other";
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
  const { w, x, t } = useW();
  const admin = useAdmin();
  const linked = isLinked(connection);
  const env = connection.managedBy === "ENV";
  const setOpen = onOpenChange;
  // A form that is open from the start (onboarding step 3) never runs openForm(): start from the same values it sets,
  // else Gemini shows with an empty Adres (2026-12-13).
  const [preset, setPreset] = useState<Preset>(() => (linked ? presetOf(connection) : "gemini"));
  const [url, setUrl] = useState(() => (linked ? (connection.baseUrl ?? "") : PRESETS.gemini.baseUrl));
  const [model, setModel] = useState(() => (linked ? (connection.model ?? "") : ""));
  const [name, setName] = useState(() => (linked ? (connection.providerName ?? "") : (PRESETS.gemini.name ?? "")));
  const [key, setKey] = useState("");
  const [busy, setBusy] = useState(false);
  const [errors, setErrors] = useState<{ url?: string; model?: string; key?: string; price?: string }>({});
  // ADR 0043 section 7: the model's price (dollars per million tokens, as typed) and the form's live estimate (null = nothing to show)
  const [inP, setInP] = useState(() => (linked ? priceOf(connection)[0] : ""));
  const [outP, setOutP] = useState(() => (linked ? priceOf(connection)[1] : ""));
  const [estimate, setEstimate] = useState<{ key: string; cost: CoachCost | null } | null>(null);
  const [line, setLine] = useState<string | null>(null);
  const [generic, setGeneric] = useState(false);
  const [done, setDone] = useState(false);
  // R34: the provider's model list. Keyed by what the request was made for, so editing address/key/kind drops it (no effects).
  const [list, setList] = useState<{ sig: string; models: string[] } | null>(null);
  const [loadingModels, setLoadingModels] = useState(false);
  const [listOpen, setListOpenRaw] = useState(false);
  // R39.5: the backup model row has its own picker state on the same loaded list (one open at a time)
  const [fallback, setFallback] = useState(() => (linked ? (connection.fallbackModel ?? "") : ""));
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
  const keyFirst = (preset === "gemini" || preset === "perplexity") && key === "" && !keyKept;
  // R48.6: Perplexity has no address row, so an address problem is shown on the key row; its Model is chosen for the user
  const chosen = preset === "perplexity";
  const addressError = (code: string): typeof errors =>
    chosen ? { key: w("error.COACH_UNREACHABLE.perplexity") } : { url: w(code === INVALID_URL ? "error.INVALID_URL.model" : "error.COACH_UNREACHABLE") };

  // ADR 0043 section 7: once Model is filled and the price fields are valid (both or neither), ask the server what this model would
  // cost, 400 ms after the last change. Only the address, model and prices go out (never the key). The newest answer wins (the cleanup
  // drops an older one, also when the form closes or unmounts); a failure or `cost: null` just hides the lines.
  const prices = parsePrices(inP, outP);
  const modelName = model.trim();
  const estimating = open && !env && modelName !== "" && prices.kind === "ok";
  const askIn = prices.kind === "ok" ? prices.input : null;
  const askOut = prices.kind === "ok" ? prices.output : null;
  const askUrl = url.trim();
  // An answer is shown only for the inputs it was asked for: while a new request waits, the old model's amount is gone.
  const askKey = JSON.stringify([askUrl, modelName, askIn, askOut]);
  useEffect(() => {
    if (!estimating) return;
    let current = true;
    const timer = setTimeout(() => {
      estimateCoachCost({ baseUrl: askUrl, model: modelName, inputUsdPerMillion: askIn, outputUsdPerMillion: askOut })
        .then((r) => current && setEstimate({ key: askKey, cost: r.cost }))
        .catch(() => current && setEstimate(null));
    }, ESTIMATE_DELAY_MS);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [estimating, askUrl, modelName, askIn, askOut, askKey]);
  const liveCost = estimating && estimate?.key === askKey ? estimate.cost : null;
  // the built-in price as the field's placeholder: the picked model's (live), else the saved connection's while the model is unchanged
  const tabled = liveCost?.priceSource === "TABLE" ? liveCost : connection.cost?.priceSource === "TABLE" && connection.model === modelName ? connection.cost : null;

  function closeForm() {
    editKey(""); // the key lives in state only while the form is open
    setEstimate(null);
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
    setErrors({});
    setLine(null);
    setGeneric(false);
    if (url.trim() === "") return setErrors({ url: w("model.urlRequired") }); // #297: no server to ask yet, as in the app
    setLoadingModels(true);
    try {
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
      if (code === INVALID_URL || code === COACH_UNREACHABLE) setErrors(addressError(code));
      // #196: "fill in the key again" only when none was sent; a typed one that is refused as it stands is not a right key
      else if (code === "INVALID_FORMAT") setErrors({ key: w(key === "" ? "model.keyRequired" : "error.COACH_KEY_REJECTED") });
      else if (code === COACH_KEY_REJECTED) setErrors({ key: w("error.COACH_KEY_REJECTED") });
      else if (code === SECRETS_KEY_MISSING) setLine(secretsMissingWords(w, secretsReason, admin));
      else if (code === ENV_MANAGED) {
        try {
          onChanged(await getCoachConnection());
        } catch {
          setGeneric(true);
        }
        closeForm();
      } else if (isDemoRefusal(err)) setLine(t.auth.demo.readOnly);
      else setGeneric(true);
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
    const [priceIn, priceOut] = linked ? priceOf(connection) : ["", ""];
    setInP(priceIn);
    setOutP(priceOut);
    setEstimate(null);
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
    // R48.3: only a kind change sets the new kind's defaults; a tap on the kind already shown keeps what is there.
    // R39 review: a backup name belongs to the old server (the new kind's default backup is "" except Perplexity's).
    // A model is dropped only when it was a Perplexity default that means nothing to the next kind.
    if (p !== preset) {
      setInP(""); // a price belongs to one model on one server: like the backup, it does not follow a kind change (ADR 0043 section 7)
      setOutP("");
      setFallback(PRESETS[p].fallback);
      if (PRESETS[p].model !== "" || preset === "perplexity") setModel(PRESETS[p].model);
    }
    setPreset(p);
    setUrl(PRESETS[p].baseUrl);
    setName(PRESETS[p].name ?? "");
  }

  const providerName = (c: CoachConnection) => c.providerName ?? w("provider.unknown");
  const providerLabel = (p: Preset) => w(`model.preset.${p}`);

  async function save(e: FormEvent) {
    e.preventDefault();
    const found: typeof errors = {};
    if (url.trim() === "") found.url = w("model.urlRequired");
    if (model.trim() === "") found.model = w("model.required");
    if (preset === "perplexity" && key === "" && !keyKept) found.key = w("model.keyNeeded");
    if (prices.kind === "both") found.price = t.cost.words["model.price.both"];
    if (prices.kind === "invalid") found.price = t.cost.words["model.price.invalid"];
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
        providerName: preset === "other" ? name.trim() || null : preset === "gemini" ? PRESETS.gemini.name : preset === "perplexity" ? PRESETS.perplexity.name : providerLabel("ollama"),
        apiKey: key === "" ? null : key, // null = keep the stored key
        // an unlinked connection may carry null for this flag; the new link then says false instead of echoing null
        structuredOutput: linked ? connection.structuredOutput === true : false,
        // always sent (null when empty): what the form shows is what is stored (ADR 0043 C10)
        inputUsdPerMillion: askIn,
        outputUsdPerMillion: askOut,
      });
      onChanged(saved);
      closeForm();
      setDone(true);
    } catch (err) {
      const code = err instanceof ApiError ? err.code : null;
      if (code === INVALID_URL || code === COACH_UNREACHABLE) setErrors(addressError(code));
      else if (code === COACH_KEY_REJECTED) setErrors({ key: w("error.COACH_KEY_REJECTED") });
      else if (code === SECRETS_KEY_MISSING) setLine(secretsMissingWords(w, secretsReason, admin));
      else if (code === ENV_MANAGED) {
        try {
          onChanged(await getCoachConnection());
        } catch {
          setGeneric(true);
        }
        closeForm();
      } else if (isDemoRefusal(err)) setLine(t.auth.demo.readOnly);
      else setGeneric(true);
    } finally {
      editKey(""); // write-only: gone after every attempt
      setBusy(false);
    }
  }

  // every visible hint/error line of the key row
  const keyDescribed = ids(preset === "perplexity" ? "cm-key-help" : null, errors.key ? "cm-key-err" : keyKept ? "cm-key-hint" : null);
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
          {connection.cost && (
            <div>
              <dt>{t.cost.words["model.cost.title"]}</dt>
              <dd>
                <CostLines cost={connection.cost} hint={connection.managedBy === "UI"} />
              </dd>
            </div>
          )}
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
              options={PRESET_ORDER.map((p) => ({ value: p, label: providerLabel(p) }))}
            />
            {preset !== "perplexity" && (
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
            )}
            {preset === "other" && (
              <div className="cs-field">
                <label htmlFor="cm-name">{w("model.name")}</label>
                <input id="cm-name" value={name} onChange={(e) => setName(e.target.value)} />
              </div>
            )}
            <div className="cs-field">
              <label htmlFor="cm-key">{w("model.key")}</label>
              <input id="cm-key" type="password" autoComplete="new-password" spellCheck={false} value={key} aria-describedby={keyDescribed} aria-invalid={errors.key ? true : undefined} onChange={(e) => {
                  editKey(e.target.value);
                  retry();
                }} />
              {preset === "perplexity" && (
                <p className="cs-hint" id="cm-key-help">
                  {w("model.keyHelp.perplexity")}{" "}
                  <a href={PERPLEXITY_CONSOLE} target="_blank" rel="noopener noreferrer">
                    {w("model.keyLink.perplexity") + NBSP}
                    <span className="ui-sr">{w("model.keyLink.newTab")}</span>
                    <span aria-hidden="true">↗</span>
                  </a>
                </p>
              )}
              {keyKept && !errors.key && (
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
                  aria-describedby={ids(errors.model ? "cm-model-err" : null, noModels ? "cm-model-hint" : null, chosen ? "cm-model-chosen" : null)}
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
                    data-preset={preset}
                    data-invalid={errors.model ? "" : undefined}
                    aria-describedby={ids(errors.model ? "cm-model-err" : null, keyFirst && !chosen ? "cm-model-hint" : null, chosen ? "cm-model-chosen" : null)}
                    onClick={() => (expanded ? setListOpen(false) : void loadModels())}
                  >
                    <span>{loadingModels ? w("model.loadingModels") : model || w("model.pick")}</span>
                    {!(keyFirst || loadingModels) && (
                      <span className="wk-chevd" aria-hidden="true" data-open={expanded ? "" : undefined}>
                        <Chevron />
                      </span>
                    )}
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
              {keyFirst && !free && !chosen && (
                <p className="cs-hint" id="cm-model-hint">
                  {w("model.keyFirst")}
                </p>
              )}
              {chosen && (
                <p className="cs-hint" id="cm-model-chosen">
                  {w(keyFirst && !free ? "model.chosenKeyFirst" : "model.chosenForYou")}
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
                    data-preset={preset}
                    aria-describedby="cm-fallback-hint"
                    onClick={() => (fbExpanded ? setFbListOpen(false) : void loadModels("fallback"))}
                  >
                    <span>{fallback || w("model.fallbackNone")}</span>
                    {!(keyFirst || loadingModels) && (
                      <span className="wk-chevd" aria-hidden="true" data-open={fbExpanded ? "" : undefined}>
                        <Chevron />
                      </span>
                    )}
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
            {/* the price group: its legend is a group title like Soort's (not a third field label), the two short number
                fields side by side where they fit */}
            <fieldset className="cs-field cm-price">
              <legend>{t.cost.words["model.price.title"]}</legend>
              <div className="cm-price-pair">
                {(
                  [
                    ["cm-price-in", "model.price.input", "model.price.input.spoken", inP, setInP, tabled?.inputUsdPerMillion],
                    ["cm-price-out", "model.price.output", "model.price.output.spoken", outP, setOutP, tabled?.outputUsdPerMillion],
                  ] as const
                ).map(([id, label, spoken, value, set, table]) => (
                  <div className="cs-field" key={id}>
                    <label htmlFor={id}>{t.cost.words[label]}</label>
                    {/* #173: the "$" stands in the field, before the number; it is not part of the value and the spoken name says the unit */}
                    <div className="cm-money">
                      <span aria-hidden="true">$</span>
                      <input
                        id={id}
                        type="text"
                        inputMode="decimal"
                        autoComplete="off"
                        spellCheck={false}
                        aria-label={t.cost.words[spoken]}
                        value={value}
                        placeholder={table === null || table === undefined ? undefined : priceText(table)}
                        aria-invalid={errors.price ? true : undefined}
                        aria-describedby={ids("cm-price-hint", errors.price ? "cm-price-err" : null)}
                        onChange={(e) => {
                          set(e.target.value);
                          setErrors((p) => ({ ...p, price: undefined }));
                        }}
                      />
                    </div>
                  </div>
                ))}
              </div>
              <p className="cs-hint" id="cm-price-hint">
                {t.cost.words["model.price.hint"]}
              </p>
              {errors.price && (
                <p className="cs-err" id="cm-price-err" role="alert">
                  {errors.price}
                </p>
              )}
            </fieldset>
            {/* the live estimate of the model being picked: a polite live region that always exists, no focus move */}
            <div className="cm-estimate" aria-live="polite" data-testid="cost-estimate">
              {/* named like the summary row, so the amount is not an orphan line under the price hint */}
              {liveCost && (
                <>
                  <p className="cm-estimate-h">{t.cost.words["model.cost.title"]}</p>
                  <CostLines cost={liveCost} hint={false} />
                </>
              )}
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
  const [failed, setFailed] = useState<boolean | "demo">(false); // "demo": ADR 0044 D12
  if (!isLinked(connection) || connection.managedBy === "ENV") return null;

  async function unlink() {
    setBusy(true);
    setFailed(false);
    try {
      await deleteCoachConnection();
      onChanged(unlinked(connection));
      setConfirm(false);
    } catch (err) {
      setFailed(isDemoRefusal(err) ? "demo" : true);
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
          <button type="button" className="wk-textbtn wk-del wk-flush ls-verb" onClick={() => setConfirm(true)}>
            {w("model.remove")}
          </button>
          <p className="cs-hint">{note}</p>
        </>
      )}
      {failed && (
        <p className="cs-err" role="alert">
          {failed === "demo" ? t.auth.demo.readOnly : w("action.notSaved")}
        </p>
      )}
    </section>
  );
}
