"use client";

import { useEffect, useMemo, useState } from "react";
import { useLang, useT } from "@/components/i18n/LangProvider";
import { getGarminMode, type GarminMode, type Status } from "@/lib/api";
import { makeN } from "@/lib/nogarmin";
import { makeW } from "@/lib/planWords";
import type { Dict } from "@/lib/i18n";

export type OnboardingKey = keyof Dict["onboarding"]["words"];

/**
 * The ADR 0033 section 13 words (`n("nog.weight.add")`), the section 12 rows they read (`o`: `fn.bodyData`,
 * `fn.error.GARMIN_CONNECTED`; E29, E30), the ADR 0021 words they reuse (`w`: kind.*, intensity.*), the language.
 */
export function useNog() {
  const t = useT();
  const { lang } = useLang();
  const n = useMemo(() => makeN(t), [t]);
  const w = useMemo(() => makeW(t), [t]);
  const o = useMemo(() => (key: OnboardingKey): string => t.onboarding.words[key], [t]);
  return { n, w, o, x: t.week.extra, t, lang };
}

/**
 * The mode for a page that already has /api/status: asked only when the call came from the check-in alone (a connected
 * user's reads do not change); null until known, CONNECTED when the call is from Garmin.
 */
export function useModeOf(s: Pick<Status, "verdict"> | null): GarminMode | null {
  const checkin = s !== null && s.verdict.call.basis === "CHECKIN";
  const [mode, setMode] = useState<GarminMode | null>(null);
  useEffect(() => {
    if (!checkin) return;
    let live = true;
    void getGarminMode().then((m) => live && setMode(m));
    return () => {
      live = false;
    };
  }, [checkin]);
  return s === null ? null : checkin ? mode : "CONNECTED";
}

/**
 * O3 fix 2 C9: whether the person has no connected Garmin, for a page that reads GET /api/weight anyway: its `canEnter` is
 * true exactly when the mode is not CONNECTED (section 9). When that read failed, GET /api/functions answers (any non-200 =
 * CONNECTED). null while unknown: a line whose words depend on it (the weight and floor lines that name Garmin, the chart
 * key) holds until then, so a person without a Garmin never sees them flash by.
 */
export function useNoGarmin(weight: { state: "loading" } | { state: "failed" } | { state: "ready"; data: { canEnter?: boolean } }): boolean | null {
  const failed = weight.state === "failed";
  const [fallback, setFallback] = useState<boolean | null>(null);
  useEffect(() => {
    if (!failed) return;
    let live = true;
    void getGarminMode().then((m) => live && setFallback(m !== "CONNECTED"));
    return () => {
      live = false;
    };
  }, [failed]);
  if (weight.state === "ready") return weight.data.canEnter === true;
  return failed ? fallback : null;
}

/**
 * The Garmin mode from GET /api/functions: null while it is being read, CONNECTED for any non-200 (section 9). `reread`
 * is for a 409 GARMIN_CONNECTED: the entry then gives way.
 */
export function useGarminMode(): { mode: GarminMode | null; reread: () => void } {
  const [mode, setMode] = useState<GarminMode | null>(null);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    let live = true;
    void getGarminMode().then((m) => live && setMode(m));
    return () => {
      live = false;
    };
  }, [attempt]);
  return { mode, reread: () => setAttempt((a) => a + 1) };
}
