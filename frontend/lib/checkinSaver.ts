import type { BodyAnswer } from "@/lib/api";

/**
 * v5 §13.5 "Saving, both clients" as a small state machine with no screen in it, so every order of answers can be tested without one.
 *
 *  - ONE request per track at a time. A tap while one is under way waits; only the LAST waiting tap is sent next, so the server never
 *    ends on an older answer than the card shows.
 *  - The selected word is the one tapped last, until its save fails; then it is the last answer the server STORED.
 *  - The re-read starts `delayMs` after the last tap on any track (a tap restarts the wait) and never while a save is under way.
 *    `complete` ("Meegenomen") is set only when every question is STORED, no save is under way or failed, and no tap came during
 *    the re-read; any tap clears it at once.
 *  - The queue belongs to the DAY and the signed-in account, not to the card (`checkinQueue`): leaving the card keeps the running
 *    request, the waiting tap, what was stored and the planned re-read; a new day or a log-out (`forgetCheckinQueue`) ends it and
 *    nothing waiting is sent after that.
 *  - The newest knowledge wins, by the moment a read STARTED (`readStarted`, a counter of this module, taken before the request leaves).
 *    Every track remembers when its last answer was stored or served; a served status counts for a track only when nothing runs or
 *    waits on it and its read started after that moment (`serve`). A new visit clears no track.
 *  - A re-read that comes due while no card is on screen stays due and runs when a card attaches.
 *  - A late answer after `discard` is ignored.
 */
export type SaverValue = number | BodyAnswer;
export type TrackState = { kind: "pending" } | { kind: "saved" } | { kind: "failed"; value: SaverValue; retrying: boolean; error?: unknown };

/** One counter for "a read started" and "an answer was stored": a later number means later, whoever took it. */
let clock = 0;
/** The start moment of a read: take it BEFORE its request leaves, never from the served data. */
export const readStarted = (): number => ++clock;

export interface SaverView {
  /** What each track shows as selected. */
  picked: Record<string, SaverValue>;
  tracks: Record<string, TrackState>;
  /** Every question stored and the re-read landed ("Meegenomen"). */
  complete: boolean;
}

/** What the controller needs from the screen; replaced on every render, read only when something happens. */
export interface SaverEnv {
  /** The question ids of this visit. */
  ids: () => string[];
  /** The re-read of the verdict; resolves true when it landed. */
  reread: () => Promise<boolean>;
  /** False where "Meegenomen" must not show (a CHECKIN call: the headline above already is the check-in). */
  canComplete: () => boolean;
}

export class CheckinSaver {
  private picked: Record<string, SaverValue>;
  private stored: Record<string, SaverValue>;
  /** Per track: the moment of the newest knowledge (an answer stored, or a read that started after the one before). */
  private at: Record<string, number> = {};
  private tracks: Record<string, TrackState> = {};
  private inflight: Record<string, SaverValue> = {};
  private waiting: Record<string, SaverValue> = {};
  private complete = false;
  private dirty = false;
  private due = false;
  private taps = 0;
  private generation = 0;
  /** A card is on screen: only then can "Meegenomen" be set (it is a line of that card). */
  private attached = false;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private listeners = new Set<() => void>();
  private view: SaverView;
  private env: SaverEnv = { ids: () => [], reread: () => Promise.resolve(false), canComplete: () => true };

  constructor(
    initial: Record<string, SaverValue>,
    private readonly send: (id: string, value: SaverValue) => Promise<unknown>,
    private readonly delayMs: number,
  ) {
    this.picked = { ...initial };
    this.stored = { ...initial };
    this.view = this.snapshot();
  }

  setEnv(env: SaverEnv): void {
    this.env = env;
  }

  /** Mount: returns the unmount. The queue goes on without the card (requests, the waiting tap, the re-read). */
  attach(): () => void {
    this.attached = true;
    if (this.due && !this.busy()) this.fire(); // a re-read that came due while no card was there
    return () => {
      this.attached = false;
    };
  }

  /** A new visit of the card: "Meegenomen" and the opened state are per visit; the rest of the queue stays. */
  startVisit(): void {
    this.complete = false;
    this.view = this.snapshot();
  }

  /** Some track is saving, waiting or failed: the card stays open with its line (also when the served status says all is answered). */
  active(): boolean {
    return Object.values(this.tracks).some((t) => t.kind === "pending" || t.kind === "failed");
  }

  /**
   * A served status whose read started at `readAt`. A track takes the served answer (selected and stored, whoever gave it) only when
   * nothing runs or waits on it and the read started AFTER its newest knowledge; a failed line goes with it when the served answer is
   * another than the stored one. An older read changes nothing.
   */
  serve(served: Record<string, SaverValue>, readAt: number, quiet = false): void {
    let changed = false;
    const picked = { ...this.picked };
    const stored = { ...this.stored };
    const tracks = { ...this.tracks };
    for (const [id, value] of Object.entries(served)) {
      if (this.inflight[id] !== undefined || this.waiting[id] !== undefined) continue;
      if (readAt <= (this.at[id] ?? 0)) continue;
      this.at[id] = readAt;
      if (stored[id] === value && picked[id] === value) continue;
      picked[id] = value;
      stored[id] = value;
      delete tracks[id];
      changed = true;
    }
    if (!changed) return;
    this.picked = picked;
    this.stored = stored;
    this.tracks = tracks;
    // quiet: while a card is being drawn (no listener may be told then)
    if (quiet) this.view = this.snapshot();
    else this.emit();
  }

  /** The day ended or the person left: forget everything, send nothing that waits, and tell no card (it is being replaced or gone). */
  discard(): void {
    this.listeners.clear();
    this.generation++;
    this.picked = {};
    this.stored = {};
    this.at = {};
    this.tracks = {};
    this.inflight = {};
    this.waiting = {};
    this.complete = false;
    this.dirty = false;
    this.due = false;
    this.clearTimer();
    this.view = this.snapshot();
  }

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  getView = (): SaverView => this.view;

  /** The person tapped a word. */
  tap(id: string, value: SaverValue): void {
    this.touch();
    this.picked = { ...this.picked, [id]: value };
    this.tracks = { ...this.tracks, [id]: { kind: "pending" } };
    if (this.inflight[id] !== undefined) this.waiting[id] = value;
    else this.start(id, value);
    this.arm();
    this.emit();
  }

  /** "Opnieuw": the same answer again, the button stays where it is while it sends. */
  retry(id: string): void {
    const t = this.tracks[id];
    if (t?.kind !== "failed" || t.retrying) return;
    this.touch();
    this.picked = { ...this.picked, [id]: t.value };
    this.tracks = { ...this.tracks, [id]: { ...t, retrying: true } };
    this.start(id, t.value);
    this.arm();
    this.emit();
  }

  private touch(): void {
    this.taps++;
    this.complete = false;
    this.due = false;
  }

  private busy(): boolean {
    return Object.keys(this.inflight).length > 0;
  }

  private start(id: string, value: SaverValue): void {
    const g = this.generation;
    this.inflight[id] = value;
    this.send(id, value).then(
      () => this.settle(id, value, true, g),
      (e: unknown) => this.settle(id, value, false, g, e),
    );
  }

  private settle(id: string, value: SaverValue, ok: boolean, g: number, error?: unknown): void {
    if (g !== this.generation) return;
    delete this.inflight[id];
    if (ok) {
      this.stored = { ...this.stored, [id]: value };
      this.at[id] = ++clock; // only a read that starts after this answer was stored may replace it
      this.dirty = true;
    }
    const next = this.waiting[id];
    delete this.waiting[id];
    if (next !== undefined && !(ok && next === value)) {
      this.tracks = { ...this.tracks, [id]: { kind: "pending" } };
      this.start(id, next);
    } else if (ok) {
      this.tracks = { ...this.tracks, [id]: { kind: "saved" } };
    } else {
      const picked = { ...this.picked };
      const stored = this.stored[id];
      if (stored === undefined) delete picked[id];
      else picked[id] = stored;
      this.picked = picked;
      this.tracks = { ...this.tracks, [id]: { kind: "failed", value, retrying: false, error } };
    }
    if (this.due && !this.busy()) this.fire();
    this.emit();
  }

  private clearTimer(): void {
    if (this.timer) clearTimeout(this.timer);
    this.timer = null;
  }

  private arm(): void {
    this.clearTimer();
    this.timer = setTimeout(() => {
      this.timer = null;
      if (this.busy()) this.due = true;
      else this.fire();
    }, this.delayMs);
  }

  private fire(): void {
    if (!this.attached) {
      this.due = true; // no card to show it: stays due, runs when one attaches
      return;
    }
    this.due = false;
    if (!this.dirty) return;
    this.dirty = false;
    const taps = this.taps;
    const g = this.generation;
    void this.env
      .reread()
      .catch(() => false)
      .then((ok) => {
        if (!ok || !this.attached || g !== this.generation || taps !== this.taps || this.busy() || !this.env.canComplete()) return;
        const ids = this.env.ids(); // the questions of this visit only
        if (ids.some((id) => this.tracks[id]?.kind === "failed")) return;
        if (!ids.every((id) => this.stored[id] !== undefined)) return;
        this.complete = true;
        this.emit();
      });
  }

  private snapshot(): SaverView {
    return { picked: this.picked, tracks: this.tracks, complete: this.complete };
  }

  private emit(): void {
    this.view = this.snapshot();
    this.listeners.forEach((l) => l());
  }
}

/** The queue of today: one saver per day, outside any component, so it survives client-side navigation (a full page reload may lose a waiting tap). */
let current: { day: string; saver: CheckinSaver } | null = null;

/**
 * The saver of `day`; another day's saver is discarded (yesterday's word and "Meegenomen" never show under a new date). On the server
 * (no `window`) it is always a fresh saver: module state there would be shared between people.
 */
export function checkinQueue(day: string, create: () => CheckinSaver): CheckinSaver {
  if (typeof window === "undefined") return create();
  if (current?.day === day) return current.saver;
  current?.saver.discard();
  const saver = create();
  current = { day, saver };
  return saver;
}

/** The queue of `day` if there is one (a card that opens decides from it whether a save is still under way). */
export function peekCheckinQueue(day: string): CheckinSaver | null {
  return current?.day === day ? current.saver : null;
}

/** Log-out, another account, tests: nothing of the old queue shows and nothing waiting is sent. */
export function forgetCheckinQueue(): void {
  current?.saver.discard();
  current = null;
}
