"use client";

import { useState } from "react";
import { BodyMap } from "@/components/body/BodyMap";
import { useT } from "@/components/i18n/LangProvider";
import { ApiError, deleteBodyRating, putBodyRating } from "@/lib/api";
import { plainError } from "@/lib/errors";
import type { Body, BodyKind, BodySeverity, TodayEntry } from "@/lib/api";
import "./body-log.css";

interface Props {
  body: Body;
  /** Called with the Body a successful PUT/DELETE returns. The parent re-reads /api/home for the call and patterns. */
  onChanged: (body: Body) => void;
  /** A DELETE found nothing to clear (404 NO_BODY_ENTRY: another tab, or the page outlived midnight): re-read the home. */
  onStale?: () => void;
  /** A RATING (not a clear) was saved: Vandaag's "Er doet iets pijn" opens the map and returns to Vandaag from here (D81 B17). */
  onRated?: () => void;
  /** The patterns block already shows the mandated footer, so a flag note does not repeat it. */
  patternsShown?: boolean;
  className?: string;
  heading?: string;
  headingHidden?: boolean;
  headingLevel?: 2 | 3;
}

type Overlay = { part: string; entry: TodayEntry | null };


/**
 * The body map wired to the API (ADR 0009 §7). A rating shows at once (optimistic), then the server's Body replaces it;
 * when the save fails the mark is taken back, the picker stays open with the same choice, and the error is shown.
 */
export function BodyLog({ body, onChanged, onStale, onRated, patternsShown = false, className = "", heading, headingHidden, headingLevel }: Props) {
  const { home } = useT();
  const message = (e: unknown) => plainError(e, home.bodyLog.saveError);
  const [overlay, setOverlay] = useState<Overlay | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);

  const entries = overlay
    ? [...body.today.filter((e) => e.part !== overlay.part), ...(overlay.entry ? [overlay.entry] : [])]
    : body.today;

  async function run(part: string, optimistic: TodayEntry | null, call: () => Promise<Body>): Promise<boolean> {
    setSaving(true);
    setSaved(false);
    setError(null);
    setOverlay({ part, entry: optimistic });
    try {
      const next = await call();
      setOverlay(null);
      setSaved(true);
      onChanged(next);
      return true;
    } catch (e) {
      setOverlay(null);
      if (e instanceof ApiError && e.status === 404 && e.code === "NO_BODY_ENTRY") {
        // Stale page: the rating is gone already. Show what the server has instead of an error, and close the picker.
        onStale?.();
        return true;
      }
      setError(message(e));
      return false;
    } finally {
      setSaving(false);
    }
  }

  const rate = (part: string, kind: BodyKind, severity: BodySeverity) => {
    const current = body.today.find((e) => e.part === part);
    const tag = current?.ratingTagActivityId ?? null;
    const optimistic: TodayEntry = {
      part,
      kind,
      severity,
      answer: current?.answer ?? null,
      ratingTagActivityId: tag,
      answerTagActivityId: current?.answerTagActivityId ?? null,
      updatedAt: current?.updatedAt ?? "",
    };
    return run(part, optimistic, () => putBodyRating(part, kind, severity, tag)).then((ok) => {
      if (ok) onRated?.();
      return ok;
    });
  };

  const clear = (part: string) => {
    const current = body.today.find((e) => e.part === part);
    // An answer-only row stays; a rating-only row disappears.
    const optimistic = current?.answer ? { ...current, kind: null, severity: null, ratingTagActivityId: null } : null;
    return run(part, optimistic, () => deleteBodyRating(part));
  };

  return (
    <div className={`bl ${className}`}>
      <p className="bl-status" role="status">
        {saving ? home.bodyLog.saving : saved ? home.bodyLog.saved : ""}
      </p>
      <BodyMap
        entries={entries}
        open={body.open}
        highlight={body.followUps.map((f) => f.part)}
        onRate={rate}
        onClear={clear}
        flagFooter={!patternsShown}
        busy={saving}
        error={error}
        heading={heading}
        headingHidden={headingHidden}
        headingLevel={headingLevel}
      />
    </div>
  );
}
