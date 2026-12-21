"use client";

import { useEffect, useState, useSyncExternalStore } from "react";
import { checkinQueue, CheckinSaver, isRefused, type SaverEnv, type SaverValue, type SaverView, type TrackState } from "@/lib/checkinSaver";
import { putCheckin, putFollowUp, type BodyAnswer } from "@/lib/api";

/** D2: the re-read of /api/status (and /api/home) waits until 1.2 s after the last tap, so the verdict changes once. */
export const REREAD_DELAY_MS = 1200;

export const ENERGY_ID = "energy";

/** The two existing PUTs, one answer each (energy -> /api/checkin/today, a spot -> its follow-up); both end in a failed save after 10 s. */
export const sendAnswer = (id: string, value: SaverValue): Promise<unknown> =>
  id === ENERGY_ID ? putCheckin({ energy: value as number }) : putFollowUp(id, value as BodyAnswer);

/** The day's queue, made on first use by the card or the spot page (whichever comes first). */
const queueOf = (day: string, initial: Record<string, SaverValue>) => checkinQueue(day, () => new CheckinSaver(initial, sendAnswer, REREAD_DELAY_MS, isRefused));

/**
 * The saver of the day's check-in (`lib/checkinSaver.ts` holds the rules); the card only draws its view. The queue is the day's,
 * outside this component: a card that comes back finds the same running requests, waiting tap and stored answers. Every served
 * status (`readAt`: the moment its read started) fills the tracks it is newer than; there is no other way to start over.
 */
export function useCheckinSaver(day: string, served: Record<string, SaverValue>, readAt: number, env: SaverEnv): { saver: CheckinSaver; view: SaverView } {
  const [saver] = useState(() => {
    const s = queueOf(day, served);
    s.serve(served, readAt, true);
    s.startVisit();
    return s;
  });
  // the saver reads the screen's current callbacks only when something happens (a tap, a timer, an answer), never while drawing
  useEffect(() => saver.setEnv(env));
  useEffect(() => saver.attach(), [saver]);
  // the served answers as a string: an effect that runs when they change (or a newer read lands), not on every render
  const key = JSON.stringify(served);
  useEffect(() => saver.serve(JSON.parse(key) as Record<string, SaverValue>, readAt), [saver, key, readAt]);
  const view = useSyncExternalStore(saver.subscribe, saver.getView, saver.getView);
  return { saver, view };
}

/** The spot page answers a spot through the same queue as the card (v5 §13.5): its own tap, save and failure are the queue's. */
export function useSpotAnswer(
  day: string,
  part: string,
  server: BodyAnswer | null,
  readAt: number,
): { picked: BodyAnswer | null; track: TrackState | undefined; tap: (v: BodyAnswer) => void; retry: () => void } {
  const served: Record<string, SaverValue> = server === null ? {} : { [part]: server };
  const [saver] = useState(() => {
    const s = queueOf(day, served);
    s.endRefusals(); // a refusal is the last visit's (§13.5 "Refused for good"); the page opens without it
    s.serve(served, readAt, true);
    return s;
  });
  const key = JSON.stringify(served);
  useEffect(() => saver.serve(JSON.parse(key) as Record<string, SaverValue>, readAt), [saver, key, readAt]);
  const view = useSyncExternalStore(saver.subscribe, saver.getView, saver.getView);
  const picked = view.picked[part];
  return { picked: typeof picked === "string" ? picked : null, track: view.tracks[part], tap: (v) => saver.tap(part, v), retry: () => saver.retry(part) };
}
