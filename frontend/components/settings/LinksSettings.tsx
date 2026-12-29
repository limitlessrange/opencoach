"use client";

import { useCallback, useState, type FormEvent } from "react";
import { useW } from "@/components/week/useW";
import {
  addCalendarFeed,
  ApiError,
  getIntegrations,
  isDemoRefusal,
  INVALID_URL,
  MEALIE_TOKEN_REJECTED,
  MEALIE_UNREACHABLE,
  putMealie,
  removeCalendarFeed,
  removeMealie,
  SECRETS_KEY_MISSING,
  TOO_MANY_FEEDS,
  type CalendarFeed,
  type Integrations,
  type MealieStatus,
} from "@/lib/api";
import { useAdmin } from "@/components/week/useAdmin";
import { Chevron } from "@/components/ui/Chevron";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import { useKeyedRead } from "@/components/useKeyedRead";
import { nb } from "@/lib/food";
import { fill, type Vars } from "@/lib/planWords";
import { feedErrorWord, secretsMissingWords, updatedWhen } from "@/lib/planWeek";
import "@/components/week/week.css";
import "./coach-settings.css";

const MAX_FEEDS = 5;

/** Filled square = fine, hollow = not (ink, never colour); the words carry the meaning. */
const Square = ({ ok }: { ok: boolean }) => (
  <span className="ls-sq" aria-hidden="true">
    {ok ? "■" : "□"}
  </span>
);

type Load = { kind: "loading" } | { kind: "error" } | { kind: "ready"; data: Integrations };

/**
 * Settings > Koppelingen (D43, D44): calendar feeds and Mealie. Secrets are write-only: password fields, never
 * prefilled, cleared after every save, never shown again (the API returns status only).
 */
export function LinksSettings() {
  const { w, x, t } = useW();
  const cw = (key: keyof typeof t.calendar.words, vars?: Vars) => fill(t.calendar.words[key], vars);
  const first = useKeyedRead<Integrations>("links", getIntegrations);
  const [fresh, setFresh] = useState<Integrations | null>(null);
  const admin = useAdmin();
  const [addOpen, setAddOpen] = useState(false);
  const [label, setLabel] = useState("");
  const [url, setUrl] = useState("");
  const [feedError, setFeedError] = useState<string | null>(null);
  const [feedMax, setFeedMax] = useState(false);
  const [confirmFeed, setConfirmFeed] = useState<number | null>(null);
  const [mealieOpen, setMealieOpen] = useState(false);
  const [address, setAddress] = useState("");
  const [token, setToken] = useState("");
  const [mealieError, setMealieError] = useState<{ field: "url" | "token"; text: string } | null>(null);
  const [confirmMealie, setConfirmMealie] = useState(false);
  const [busy, setBusy] = useState(false);
  // the one line under the sections: "not saved", or (ADR 0044 D12) the demo's refusal
  const [generic, setGeneric] = useState<boolean | "demo">(false);

  const refresh = useCallback(async () => {
    try {
      setFresh(await getIntegrations());
    } catch {
      // keep what is shown
    }
  }, []);
  const outcome = first.outcome;
  const failed = outcome !== null && typeof outcome === "object" && "ok" in outcome && (outcome as { ok: unknown }).ok === false;
  const load: Load = fresh ? { kind: "ready", data: fresh } : outcome === null ? { kind: "loading" } : failed ? { kind: "error" } : { kind: "ready", data: outcome as Integrations };

  if (load.kind === "loading") return <SettingsSkeleton rows={6} />;
  if (load.kind === "error") return <SettingsLoadError message={w("settings.loadError")} onRetry={first.retry} />;
  const data = load.data;
  // D67: device sources first (label, then oldest first), then ICS feeds in server order (the sort is stable)
  const devices = data.calendar.feeds.filter((f) => f.kind === "DEVICE").sort((a, b) => a.label.localeCompare(b.label) || a.id - b.id);
  const icsFeeds = data.calendar.feeds.filter((f) => f.kind !== "DEVICE");
  const feeds = [...devices, ...icsFeeds];
  const atMax = icsFeeds.length >= MAX_FEEDS || feedMax; // the 5-link limit counts ICS feeds only (ADR 0023 §5)
  const mealie: MealieStatus = data.mealie;

  const urlErrorWords = (e: unknown, kind: "feed" | "mealie"): string | null => {
    const code = e instanceof ApiError ? e.code : null;
    if (code === INVALID_URL) return w(kind === "feed" ? "error.INVALID_URL.feed" : "error.INVALID_URL.mealie");
    if (code === MEALIE_TOKEN_REJECTED) return w("error.MEALIE_TOKEN_REJECTED");
    if (code === MEALIE_UNREACHABLE) return w("error.MEALIE_UNREACHABLE");
    return null;
  };

  async function addFeed(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setFeedError(null);
    setGeneric(false);
    try {
      await addCalendarFeed(label.trim(), url.trim());
      setAddOpen(false);
      setLabel("");
      await refresh();
    } catch (err) {
      const code = err instanceof ApiError ? err.code : null;
      if (code === TOO_MANY_FEEDS) {
        setFeedMax(true);
        setAddOpen(false);
      } else if (code === SECRETS_KEY_MISSING) {
        await refresh();
      } else {
        const words = urlErrorWords(err, "feed");
        if (words) setFeedError(words);
        else setGeneric(isDemoRefusal(err) ? "demo" : true);
      }
    } finally {
      setUrl(""); // the link is write-only: gone after every attempt
      setBusy(false);
    }
  }

  async function removeFeed(id: number) {
    setBusy(true);
    try {
      await removeCalendarFeed(id);
      setConfirmFeed(null);
      setFeedMax(false);
      await refresh();
    } catch {
      setGeneric(true);
    } finally {
      setBusy(false);
    }
  }

  async function saveMealie(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setMealieError(null);
    setGeneric(false);
    try {
      await putMealie(address.trim() === "" ? null : address.trim(), token);
      setMealieOpen(false);
      await refresh();
    } catch (err) {
      if (err instanceof ApiError && err.code === SECRETS_KEY_MISSING) await refresh();
      else {
        const words = urlErrorWords(err, "mealie");
        // INVALID_URL and UNREACHABLE concern the address, TOKEN_REJECTED the token: each under its own field
        const code = err instanceof ApiError ? err.code : null;
        if (words) setMealieError({ field: code === MEALIE_TOKEN_REJECTED ? "token" : "url", text: words });
        else setGeneric(isDemoRefusal(err) ? "demo" : true);
      }
    } finally {
      setToken(""); // the token is write-only: gone after every attempt
      setBusy(false);
    }
  }

  async function unlinkMealie() {
    setBusy(true);
    try {
      await removeMealie();
      setConfirmMealie(false);
      setMealieOpen(false);
      await refresh();
    } catch (err) {
      setGeneric(isDemoRefusal(err) ? "demo" : true);
    } finally {
      setBusy(false);
    }
  }

  // #144: `nb` binds each " · " to the part before it, so no line of a status starts with a dot
  const feedStatus = (f: CalendarFeed) =>
    nb(
      f.status === "OK"
        ? // D69: a device row reads like a feed; stale (the server's flag, never computed here) adds the tail naming the device
          w("feed.OK", { time: updatedWhen(f.lastFetchedAt) }) + (f.kind === "DEVICE" && f.stale ? ` · ${cw("calendar.device.stale", { label: f.label })}` : "")
        : f.status === "PENDING" ? w("feed.PENDING") : w("feed.FAILED", { error: feedErrorWord(w, f.errorCode) }),
    );

  const mealieStatusText = nb(
    mealie.status === "OK"
      ? w("mealie.status.OK", { n: mealie.recipeCount ?? 0, time: updatedWhen(mealie.lastFetchedAt) })
      : mealie.status === "PENDING"
        ? w("mealie.status.PENDING")
        : mealie.errorCode === "RELINK" // R22: the stored token no longer decrypts; NOT_MEALIE and the rest keep FAILED
          ? w("mealie.status.RELINK")
          : w("mealie.status.FAILED"),
  );

  const openMealieForm = () => {
    setAddress(mealie.baseUrl ?? "");
    setToken("");
    setMealieError(null);
    setMealieOpen(true);
  };

  return (
    <div className="ls-page" data-state="ready">
      <p className="cs-hint ls-intro">{data.secretsReady ? w("settings.linksIntro") : secretsMissingWords(w, data.secretsReason, admin)}</p>

      <section className="cs-group" aria-labelledby="ls-cal-h">
        <h2 id="ls-cal-h">{w("settings.calendar")}</h2>
        <ul className="ls-list">
          {feeds.map((f) => {
            const device = f.kind === "DEVICE";
            const name = device ? cw("calendar.device.rowLabel", { label: f.label }) : f.label;
            return (
            <li key={f.id} className="ls-feed">
              <div className="ls-feedmain">
                <b>{name}</b>
                <span className="ls-status">
                  <Square ok={f.status === "OK" && !(device && f.stale)} />
                  {feedStatus(f)}
                </span>
              </div>
              {confirmFeed === f.id ? (
                <div className="ls-confirm" role="alertdialog" aria-label={`${w("feed.remove")}: ${name}`}>
                  {device ? (
                    <>
                      <p>{cw("calendar.device.removeTitle", { label: f.label })}</p>
                      <p className="cs-hint">{cw("calendar.device.removeNoteOther", { label: f.label })}</p>
                    </>
                  ) : (
                    <p>{w("feed.removeNote")}</p>
                  )}
                  <div className="cs-row">
                    <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirmFeed(null)}>
                      {x.cancel}
                    </button>
                    <button type="button" className="wk-outline" disabled={busy} onClick={() => void removeFeed(f.id)}>
                      {device ? cw("calendar.device.turnOff") : w("feed.remove")}
                    </button>
                  </div>
                </div>
              ) : (
                <button type="button" className="wk-textbtn wk-del wk-flushr" aria-label={`${w("feed.remove")}: ${name}`} onClick={() => setConfirmFeed(f.id)}>
                  {w("feed.remove")}
                </button>
              )}
            </li>
            );
          })}
        </ul>
        {data.secretsReady &&
          (atMax ? (
            <p className="cs-hint">{w("settings.calendarMax")}</p>
          ) : addOpen ? (
            <form className="cs-form" onSubmit={(e) => void addFeed(e)}>
              <p className="cs-hint">{w("settings.calendarHelp")}</p>
              <div className="cs-field">
                <label htmlFor="ls-label">{w("settings.calendarName")}</label>
                <input id="ls-label" value={label} placeholder={w("settings.calendarNamePlaceholder")} onChange={(e) => setLabel(e.target.value)} />
              </div>
              <div className="cs-field">
                <label htmlFor="ls-url">{w("settings.calendarUrl")}</label>
                <input id="ls-url" type="password" autoComplete="off" spellCheck={false} value={url} aria-invalid={feedError ? true : undefined} aria-describedby={feedError ? "ls-url-err" : undefined} onChange={(e) => setUrl(e.target.value)} />
                {feedError && (
                  <p className="cs-err" id="ls-url-err" role="alert">
                    {feedError}
                  </p>
                )}
              </div>
              <div className="cs-row">
                <button type="button" className="ui-btn2" disabled={busy} onClick={() => { setAddOpen(false); setUrl(""); setFeedError(null); }}>
                  {x.cancel}
                </button>
                <button type="submit" className="wk-primary" disabled={busy || url === "" || label.trim() === ""}>
                  {x.save}
                </button>
              </div>
            </form>
          ) : (
            <button type="button" className="ls-open" onClick={() => setAddOpen(true)} aria-expanded={false}>
              {w("settings.calendarAdd")}
              <span className="wk-chevd" aria-hidden="true">
                <Chevron />
              </span>
            </button>
          ))}
        <p className="cs-hint">{cw("calendar.device.webNote")}</p>
      </section>

      <section className="cs-group" aria-labelledby="ls-mealie-h">
        <h2 id="ls-mealie-h">{w("settings.mealie")}</h2>
        {mealie.configured && (
          <dl className="cs-dl">
            <div>
              <dt>{w("settings.mealieUrl")}</dt>
              <dd>{mealie.baseUrl ?? "—"}</dd>
            </div>
            <div>
              <dt>{x.status}</dt>
              <dd>
                <span className="ls-status">
                  <Square ok={mealie.status === "OK"} />
                  {mealieStatusText}
                </span>
              </dd>
            </div>
          </dl>
        )}
        {data.secretsReady &&
          (mealieOpen ? (
            <form className="cs-form" onSubmit={(e) => void saveMealie(e)}>
              <p className="cs-hint">{w("settings.mealieHelp")}</p>
              <div className="cs-field">
                <label htmlFor="ls-addr">{w("settings.mealieUrl")}</label>
                <input id="ls-addr" value={address} aria-invalid={mealieError?.field === "url" ? true : undefined} aria-describedby={mealieError?.field === "url" ? "ls-addr-err" : undefined} onChange={(e) => setAddress(e.target.value)} />
                {mealieError?.field === "url" && (
                  <p className="cs-err" id="ls-addr-err" role="alert">
                    {mealieError.text}
                  </p>
                )}
              </div>
              <div className="cs-field">
                <label htmlFor="ls-token">{w("settings.mealieToken")}</label>
                <input id="ls-token" type="password" autoComplete="new-password" spellCheck={false} value={token} aria-describedby={mealieError?.field === "token" ? "ls-token-err" : undefined} onChange={(e) => setToken(e.target.value)} />
                {mealieError?.field === "token" && (
                  <p className="cs-err" id="ls-token-err" role="alert">
                    {mealieError.text}
                  </p>
                )}
              </div>
              <div className="cs-row">
                <button type="button" className="ui-btn2" disabled={busy} onClick={() => { setMealieOpen(false); setToken(""); }}>
                  {x.cancel}
                </button>
                <button type="submit" className="wk-primary" disabled={busy || token === ""}>
                  {x.save}
                </button>
              </div>
            </form>
          ) : (
            <button type="button" className="ls-open" onClick={openMealieForm} aria-expanded={false}>
              {mealie.configured ? w("settings.mealieReplace") : w("settings.mealieConnect")}
              <span className="wk-chevd" aria-hidden="true">
                <Chevron />
              </span>
            </button>
          ))}
      </section>

      {generic && (
        <p className="cs-err" role="alert">
          {generic === "demo" ? t.auth.demo.readOnly : w("action.notSaved")}
        </p>
      )}

      {mealie.configured && (
        <section className="ls-danger" aria-label={w("settings.mealieRemove")}>
          {confirmMealie ? (
            <div className="ls-confirm" role="alertdialog" aria-label={w("settings.mealieRemove")}>
              <div className="cs-row">
                <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirmMealie(false)}>
                  {x.cancel}
                </button>
                <button type="button" className="wk-outline" disabled={busy} onClick={() => void unlinkMealie()}>
                  {w("settings.mealieRemove")}
                </button>
              </div>
            </div>
          ) : (
            <button type="button" className="wk-textbtn wk-del wk-flush ls-verb" onClick={() => setConfirmMealie(true)}>
              {w("settings.mealieRemove")}
            </button>
          )}
          <p className="cs-hint">{w("settings.mealieRemoveNote")}</p>
        </section>
      )}
    </div>
  );
}
