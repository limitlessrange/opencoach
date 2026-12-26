"use client";

import { useEffect, useEffectEvent, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { useKeyedRead } from "@/components/useKeyedRead";
import { accountErrorText } from "@/lib/account";
import { ApiError } from "@/lib/api";
import {
  CHOICES,
  RETENTION_CONFIRM_REQUIRED,
  choiceLabel,
  consequenceText,
  getPreview,
  getRetention,
  isShorter,
  putRetention,
  type Group,
  type Preview,
  type Retention,
} from "@/lib/retention";
import { RoutesSwitch } from "./RoutesSwitch";
import { SettingsLoadError, SettingsSkeleton } from "./SettingsSkeleton";
import "@/components/energy/energy.css";
import "@/components/notify/notify.css";
import "./functions.css";
import "./appearance.css";
import "./own-data.css";

type Pending = { group: Group; value: number; phase: "preview" } | { group: Group; value: number; phase: "card"; preview: Preview; error: string | null };
type Note = { group: Group; kind: "ok" | "error"; text: string };

/**
 * Instellingen > Gegevens > Hoe lang bewaren (ADR 0049 section 2.6). Two groups of choice rows. Longer, or "Alles bewaren", saves at once. Shorter reads
 * a preview of what it would delete and asks first (Annuleren first, then the verb); nothing is removed by saving, the nightly job does. The mark
 * moves only when the server answered 200. The newest tap wins: an older preview answer is dropped. The PUT names only the tapped group.
 */
export function RetentionSettings() {
  const { keep: t, account, admin } = useT();
  const { outcome, retry } = useKeyedRead("retention", getRetention);
  const [fresh, setFresh] = useState<Retention | null>(null); // the newest answer of the server after the first read
  const [pending, setPending] = useState<Pending | null>(null);
  const [saving, setSaving] = useState(false);
  const [hadError, setHadError] = useState(false); // the periods failed once: the routes switch stands under the error and while its retry reads
  const [note, setNote] = useState<Note | null>(null);
  const seq = useRef(0); // one number per tap: only the newest tap's preview may land
  const writes = useRef(0); // one per PUT: a re-read that began before one is stale
  const savingRef = useRef(false);
  const cardRef = useRef<HTMLDivElement>(null);
  const rows = useRef(new Map<string, HTMLButtonElement>());
  const lastTap = useRef<string | null>(null);
  const hadCard = useRef(false);
  const cardOpen = pending?.phase === "card";

  const stored: Retention | null = fresh ?? (outcome !== null && !("ok" in outcome) ? outcome : null);

  /** A re-read; null when it failed or a write began after it (then it says nothing newer). */
  async function reread(): Promise<Retention | null> {
    const mine = writes.current;
    try {
      const view = await getRetention();
      return writes.current === mine ? view : null;
    } catch {
      return null;
    }
  }

  const onVisible = useEffectEvent(() => {
    // Not during a save: the server may answer with the choice from before it, and that answer could land after the save's.
    if (document.visibilityState !== "visible" || savingRef.current) return;
    void reread().then((view) => view && setFresh(view));
  });
  useEffect(() => {
    const on = () => onVisible();
    document.addEventListener("visibilitychange", on);
    return () => document.removeEventListener("visibilitychange", on);
  }, []);

  useEffect(() => {
    // the card takes the focus when it opens (first button: Annuleren); closing it gives the focus back to the row that was tapped
    if (cardOpen) cardRef.current?.querySelector<HTMLElement>("button")?.focus();
    else if (hadCard.current && lastTap.current) rows.current.get(lastTap.current)?.focus();
    hadCard.current = cardOpen;
  }, [cardOpen]);

  // The periods cannot be read: the routes switch does not depend on them and stays under the error. It also stays while the retry reads, so a retry of
  // the periods never remounts it (and so never reads the routes again): same place in the tree in both branches.
  const failed = outcome !== null && "ok" in outcome && stored === null;
  if (failed && !hadError) setHadError(true);
  if (outcome === null)
    return (
      <>
        <SettingsSkeleton rows={3} />
        {hadError && <RoutesSwitch />}
      </>
    );
  if (failed)
    return (
      <>
        <SettingsLoadError message={accountErrorText(outcome.error, account)} onRetry={retry} />
        <RoutesSwitch />
      </>
    );
  if (stored === null) return <SettingsSkeleton rows={3} />;

  async function save(confirmed: boolean, group: Group, value: number | null, ok: string) {
    if (savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    writes.current++;
    let again = false;
    try {
      setFresh(await putRetention(group, value, confirmed));
      setPending(null);
      setNote({ group, kind: "ok", text: ok });
    } catch (err) {
      if (err instanceof ApiError && err.code === RETENTION_CONFIRM_REQUIRED) {
        again = true; // the stored choice was not what we thought: read again and ask anew
      } else if (confirmed) {
        setPending((p) => (p?.phase === "card" ? { ...p, error: accountErrorText(err, account) } : p));
      } else {
        setNote({ group, kind: "error", text: accountErrorText(err, account) });
      }
    }
    savingRef.current = false;
    setSaving(false);
    if (!again) return;
    const view = await reread();
    if (view === null) {
      setPending((p) => (p?.phase === "card" ? { ...p, error: accountErrorText(null, account) } : p));
      setNote(confirmed ? null : { group, kind: "error", text: account.failed });
      return;
    }
    setFresh(view); // the marks are corrected first
    setPending(null); // the old card is for the old numbers; the tap is judged again against what the server holds now
    if (view[group] === value) {
      setNote({ group, kind: "ok", text: ok }); // the server already holds this choice: the tap still gets its visible answer
      return;
    }
    choose(group, value, view);
  }

  function choose(group: Group, value: number | null, base: Retention) {
    if (savingRef.current) return;
    if (value === base[group]) return; // the choice it already is: nothing
    const mine = ++seq.current;
    lastTap.current = `${group}:${value}`;
    setNote(null);
    if (!isShorter(base[group], value)) {
      setPending(null); // a preview or card is dropped; the save follows at once
      void save(false, group, value, t.savedLonger);
      return;
    }
    const months = value as number;
    setPending({ group, value: months, phase: "preview" });
    getPreview(group, months).then(
      (preview) => {
        if (seq.current === mine) setPending({ group, value: months, phase: "card", preview, error: null });
      },
      (err: unknown) => {
        if (seq.current !== mine) return;
        setPending(null);
        setNote({ group, kind: "error", text: accountErrorText(err, account) });
      },
    );
  }

  function cancel() {
    if (savingRef.current) return;
    seq.current++;
    setPending(null);
  }

  function confirm(p: Extract<Pending, { phase: "card" }>) {
    if (stored === null) return;
    void save(true, p.group, p.value, t.saved);
  }

  const groups: { group: Group; label: string }[] = [
    { group: "history", label: t.history },
    { group: "chats", label: t.chats },
  ];
  return (
    <div className="fn-page es-page es-display kp-page" data-state="ready">
      <p className="od-text">{t.intro}</p>
      {groups.map(({ group, label }) => {
        const card = pending?.phase === "card" && pending.group === group ? pending : null;
        const line = note?.group === group ? note : null;
        return (
          <section key={group} className="es-group" aria-labelledby={`keep-${group}-h`}>
            <h2 id={`keep-${group}-h`}>{label}</h2>
            <div className="es-seg kp-seg" role="group" aria-labelledby={`keep-${group}-h`}>
              {CHOICES[group].map((v) => (
                <button
                  key={String(v)}
                  ref={(el) => {
                    if (el) rows.current.set(`${group}:${v}`, el);
                    else rows.current.delete(`${group}:${v}`);
                  }}
                  type="button"
                  aria-pressed={stored[group] === v}
                  aria-busy={(pending?.phase === "preview" && pending.group === group && pending.value === v) || undefined}
                  data-asked={card?.value === v || undefined}
                  disabled={saving}
                  onClick={() => choose(group, v, stored)}
                >
                  {choiceLabel(v, t)}
                </button>
              ))}
            </div>
            {line && (
              <p className={line.kind === "error" ? "auth-notice auth-notice-error od-line" : "fn-result od-line"} role={line.kind === "error" ? "alert" : "status"}>
                {line.text}
              </p>
            )}
            {card && (
              <div ref={cardRef} className="st-confirm" role="alertdialog" aria-label={label}>
                <p className="od-consequence">{consequenceText(group, card.preview, t)}</p>
                <p className="od-text od-note">{t.confirm.final}</p>
                {card.error && (
                  <p className="auth-notice auth-notice-error od-line" role="alert">
                    {card.error}
                  </p>
                )}
                <div className="od-confirm-actions">
                  <button type="button" className="ui-btn2" disabled={saving} onClick={cancel}>
                    {admin.users.extra.cancel}
                  </button>
                  <button type="button" className="st-outline" disabled={saving} aria-busy={saving || undefined} onClick={() => confirm(card)}>
                    {t.confirm.verb}
                  </button>
                </div>
              </div>
            )}
          </section>
        );
      })}
      <RoutesSwitch />
      <p className="od-text od-note">{t.never}</p>
    </div>
  );
}
