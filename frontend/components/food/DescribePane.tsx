"use client";

import Link from "next/link";
import { useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { useQuiet } from "@/components/week/useQuiet";
import {
  ApiError,
  COACH_DISABLED,
  COACH_UNAVAILABLE,
  ESTIMATE_DAILY_LIMIT,
  getCoachConnection,
  getCoachProfile,
  PHOTO_INVALID,
  PHOTO_UNSUPPORTED,
  postFoodEstimate,
  type FoodEstimate,
} from "@/lib/api";
import { PhotoAttach } from "@/components/ui/PhotoAttach";
import { capCodePoints, codePoints, MAX_ESTIMATE_TEXT } from "@/lib/food";
import { fill } from "@/lib/planWords";
import type { PhotoBody } from "@/lib/photo";
import { Spinner } from "./FoodBits";
import { useF } from "./useF";

type Problem = "disabled" | "unavailable" | "failed" | "busy" | "short" | "photoInvalid" | "photoUnsupported" | null;

/** F17.4: can the person describe food right now? Not while the coach is off or no model is linked; unknown counts as not yet. */
export function useDescribeAvailable(): boolean {
  const profile = useQuiet("food-coach-profile", getCoachProfile);
  const connection = useQuiet("food-coach-connection", getCoachConnection);
  return profile.state === "ready" && profile.data.enabled && !(connection.state === "ready" && connection.data.provider === "none");
}

/**
 * ADR 0022 F31.2(a): three states for the add flow's default. Only a KNOWN "coach off" or "no model linked" is unavailable;
 * while the reads have not answered (or failed) describing counts as available, so the first frame is Beschrijven.
 */
export function useDescribeState(): "available" | "unavailable" {
  const profile = useQuiet("food-coach-profile", getCoachProfile);
  const connection = useQuiet("food-coach-connection", getCoachConnection);
  const off = profile.state === "ready" && !profile.data.enabled;
  const unlinked = connection.state === "ready" && connection.data.provider === "none";
  return off || unlinked ? "unavailable" : "available";
}

/**
 * food.md 4.8: the description, the privacy line, "Schat in"; a request of up to 30 s; nothing is stored. Which states keep
 * "Schat in" (F5 review): the coach off, or a model known to be unlinked, open without field and button; a 503 after a call
 * and the daily limit keep the readable text but hide the button (a doomed tap); a failed estimate keeps it as the retry.
 */
export function DescribePane({
  text,
  onText,
  photo,
  onPhoto,
  pickRequest = false,
  onPickRequested,
  limited,
  onLimit,
  onResult,
  onQuick,
}: {
  /** ADR 0022 F17.3: the text and the photo belong to the add panel (which keeps them in memory), not to this pane. */
  text: string;
  onText: (text: string) => void;
  photo: PhotoBody | null;
  onPhoto: (photo: PhotoBody | null) => void;
  /** F17.4: ask for the picture at once (the "Foto" button on the day). */
  pickRequest?: boolean;
  onPickRequested?: () => void;
  /** The daily limit was hit during this visit: "Schat in" stays hidden until the panel is left. */
  limited: boolean;
  onLimit: () => void;
  onResult: (result: FoodEstimate) => void;
  onQuick: () => void;
}) {
  const { f, w, t, lang } = useF();
  const profile = useQuiet("food-coach-profile", getCoachProfile);
  const connection = useQuiet("food-coach-connection", getCoachConnection);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<Problem>(null);
  const [preparing, setPreparing] = useState(false); // ADR 0029: "Schat in" waits until the picked photo is in

  const knownOff = profile.state === "ready" && !profile.data.enabled;
  const knownUnlinked = connection.state === "ready" && connection.data.provider === "none";
  // coach off wins over an unlinked model (the opt-in comes first)
  const bare: "disabled" | "unlinked" | null = problem === "disabled" || knownOff ? "disabled" : knownUnlinked ? "unlinked" : null;
  const provider = (connection.state === "ready" ? connection.data.providerName : null) || w("provider.unknown");
  const length = codePoints(text);

  async function submit() {
    if (!photo && codePoints(text.trim()) < 3) return setProblem("short");
    setBusy(true);
    setProblem(null);
    try {
      onResult(await postFoodEstimate(text.trim(), lang, photo ?? undefined));
    } catch (e) {
      const code = e instanceof ApiError ? e.code : null;
      if (code === ESTIMATE_DAILY_LIMIT) onLimit();
      else
        setProblem(
          code === COACH_DISABLED
            ? "disabled"
            : code === COACH_UNAVAILABLE
              ? "unavailable"
              : code === PHOTO_INVALID
                ? "photoInvalid"
                : code === PHOTO_UNSUPPORTED
                  ? "photoUnsupported"
                  : code === "MODEL_BUSY"
                    ? "busy"
                    : e instanceof ApiError && e.status === 400
                      ? "short"
                      : "failed",
        );
    } finally {
      setBusy(false);
    }
  }

  const connect = (
    <Link className="wk-link fa-connect" href="/settings/coach">
      {w("chat.connect")}
      <Chevron />
    </Link>
  );

  if (bare === "disabled") {
    return (
      <div className="fa-describe" data-state="disabled">
        <p className="fa-state">{f("error.COACH_DISABLED")}</p>
        <Link className="wk-primary" href="/settings/coach">
          {w("optin.title")}
        </Link>
      </div>
    );
  }
  if (bare === "unlinked") {
    return (
      <div className="fa-describe" data-state="unlinked">
        <p className="fa-state">{f("error.COACH_UNAVAILABLE")}</p>
        {connect}
      </div>
    );
  }

  const noButton = limited || problem === "unavailable";
  return (
    <form
      className="fa-describe"
      aria-label={f("food.method.DESCRIBE")}
      onSubmit={(e) => {
        e.preventDefault();
        void submit();
      }}
    >
      <div className="fa-field">
        <label htmlFor="fa-text">{f("estimate.label")}</label>
        <textarea
          id="fa-text"
          rows={3}
          value={text}
          readOnly={busy || noButton}
          placeholder={f("estimate.placeholder")}
          aria-invalid={problem === "short" || undefined}
          aria-describedby={problem === "short" ? "fa-text-err" : undefined}
          onChange={(e) => onText(capCodePoints(e.target.value, MAX_ESTIMATE_TEXT))}
        />
        {length >= 450 && <p className="fa-count">{f("estimate.count", { n: length })}</p>}
        {problem === "short" && (
          <p className="fa-err" id="fa-text-err">
            {f("estimate.tooShort")}
          </p>
        )}
      </div>
      <div className="fa-photo">
        <PhotoAttach
          outlined
          photo={photo}
          onPhoto={onPhoto}
          onInvalid={() => setProblem("photoInvalid")}
          disabled={busy || noButton}
          onPreparing={setPreparing}
          pickRequest={pickRequest}
          onPickRequested={onPickRequested}
        />
      </div>
      <p className="fa-foot2">{photo ? fill(t.photo.words["photo.privacy"], { provider }) : f("estimate.privacy", { provider })}</p>
      {(problem === "photoInvalid" || problem === "photoUnsupported") && (
        <p className="fa-err" role="alert">
          {t.photo.words[problem === "photoInvalid" ? "photo.invalid" : "photo.unsupported"]}
        </p>
      )}
      {problem === "unavailable" && (
        <div className="fa-state">
          <p>{f("error.COACH_UNAVAILABLE")}</p>
          {connect}
        </div>
      )}
      {limited && (
        <div className="fa-state" role="alert">
          <p>{f("error.ESTIMATE_DAILY_LIMIT")}</p>
          <span className="fa-verbs">
            <button type="button" className="wk-textbtn fa-verb" onClick={onQuick}>
              {f("food.search.toQuick")}
            </button>
          </span>
        </div>
      )}
      {(problem === "failed" || problem === "busy") && (
        <p className="fa-state" role="alert">
          {problem === "busy" ? w("error.MODEL_BUSY") : f("error.ESTIMATE_FAILED")}
        </p>
      )}
      {busy ? (
        <p className="fa-working" role="status">
          <Spinner />
          {f("estimate.working")}
        </p>
      ) : (
        !noButton && (
          <button type="submit" className="wk-primary fa-go" disabled={preparing}>
            {f("estimate.submit")}
          </button>
        )
      )}
    </form>
  );
}
