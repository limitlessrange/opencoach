"use client";

import { useEffect, useState } from "react";
import { useQuiet } from "@/components/week/useQuiet";
import { getCoachProfile, type WeightDirection } from "@/lib/api";
import { DIRECTION_KEY, directionOfProfile, storedDirection, writeStored } from "@/lib/todayGoal";

const atTop = () => typeof window === "undefined" || window.scrollY <= 0;

/**
 * ADR 0024 4.5 (D78 section 1): the weight direction that orders Vandaag, from the existing GET /api/coach/profile (it
 * answers with the coach off). No jump: until the profile is read the page uses the direction this device last saw (first
 * run: null = day order); a changed direction is applied only at the top of the page (scroll 0), a scrolled page keeps
 * its order until it is back at the top. A failed read changes nothing.
 */
export function useGoalDirection(): WeightDirection | null {
  const profile = useQuiet("today-profile", getCoachProfile, "profile");
  const fresh = profile.state === "ready" ? directionOfProfile(profile.data) : undefined;
  const [applied, setApplied] = useState<WeightDirection | null>(storedDirection);
  const [seen, setSeen] = useState<WeightDirection | null | undefined>(undefined);

  if (fresh !== seen) {
    setSeen(fresh);
    if (fresh !== undefined && atTop()) setApplied(fresh);
  }

  const waiting = fresh !== undefined && fresh !== applied;
  useEffect(() => {
    if (fresh !== undefined) writeStored(DIRECTION_KEY, fresh ?? "none");
  }, [fresh]);
  useEffect(() => {
    if (!waiting) return;
    const onScroll = () => {
      if (atTop()) setApplied(fresh);
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, [waiting, fresh]);

  return applied;
}
