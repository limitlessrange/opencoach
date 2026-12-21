import { useCallback, useEffect, useEffectEvent, useState } from "react";

export type Failed = { ok: false; error: unknown };
/** An outcome belongs to the request key it was fetched for; any other key means "loading". */
export type Settled<O> = { key: string; outcome: O | Failed };

/**
 * One read per request key `scope#attempt`. Every retry bumps the attempt, so a key is never reused (A -> B -> A is a
 * new request). Only the effect of the current key may set state: a late answer for an older key is dropped, and
 * `outcome` is null (loading) until the current key has settled. `read` resolves to the success outcome; a rejection
 * becomes `{ ok: false, error }`. `onValue` runs with a success, only while the key is current.
 * `setSettled` lets a view extend the settled outcome (e.g. "Show older"); it must keep the key it updates.
 */
export function useKeyedRead<O>(scope: string, read: () => Promise<O>, onValue?: (value: O) => void) {
  const [attempt, setAttempt] = useState(0);
  const [settled, setSettled] = useState<Settled<O> | null>(null);
  const key = `${scope}#${attempt}`;
  const start = useEffectEvent(() => read());
  const deliver = useEffectEvent((value: O) => onValue?.(value));

  useEffect(() => {
    let live = true; // flips when the key changes or on unmount, so a late response is dropped
    start().then(
      (value) => {
        if (!live) return;
        deliver(value);
        setSettled({ key, outcome: value });
      },
      (error: unknown) => {
        if (live) setSettled({ key, outcome: { ok: false, error } });
      },
    );
    return () => {
      live = false;
    };
  }, [key]);

  const outcome = settled?.key === key ? settled.outcome : null;
  const retry = useCallback(() => setAttempt((n) => n + 1), []);
  return { key, outcome, retry, setSettled };
}
