/**
 * After a coach action is DONE the chat tells the rest of the page what to re-read (ADR 0025 section 5 `refresh`:
 * `food`, `profile`, ...). Plain window events: whatever is mounted and reads that data subscribes; nothing mounted = the
 * next mount reads fresh anyway.
 */
const EVENT = "garmincoach:refresh";

export function announceRefresh(names: string[]): void {
  if (typeof window === "undefined") return;
  for (const name of names) window.dispatchEvent(new CustomEvent<string>(EVENT, { detail: name }));
}

export function onRefresh(name: string, handler: () => void): () => void {
  const on = (e: Event) => {
    if ((e as CustomEvent<string>).detail === name) handler();
  };
  window.addEventListener(EVENT, on);
  return () => window.removeEventListener(EVENT, on);
}

const inFlight = new Map<string, Promise<unknown>>();

/**
 * Subscribers that re-read the same data after ONE announcement share one request: the first caller starts the read and
 * the key is released as soon as the current microtask queue has drained, so every listener of that dispatch joins it and
 * a LATER announcement (after another action committed) always starts a fresh read, never a read that began before the
 * commit. Only for reads started by an announcement (never for a poll or a first load).
 */
export function refreshRead<T>(key: string, read: () => Promise<T>): Promise<T> {
  const running = inFlight.get(key);
  if (running) return running as Promise<T>;
  const p = read();
  inFlight.set(key, p);
  setTimeout(() => {
    if (inFlight.get(key) === p) inFlight.delete(key);
  }, 0);
  return p;
}
