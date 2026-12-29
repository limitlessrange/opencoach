// ADR 0022 F17.3: unsent add-flow input survives closing and reopening the panel (a module variable). It belongs to ONE
// date and lives at most 3 hours; a successful add, "Opnieuw beschrijven", removing the photo and logging out clear it. On
// another date it is not shown; it waits for its own (F26.9).
//
// ADR 0022 F26 (B9): the describe TEXT (and its date) is also kept in localStorage `gc.food.draft`, so a reload does not
// lose it. STORED: exactly {v, owner, date, at, text}. NEVER STORED: the photo (no bytes, base64 or path; ADR 0029 P3), an
// estimate or its edited rows, the search words, the Snel form, the chosen meal or the method. The record is read
// when nothing of that date is in memory, and used only for the same owner, the same date and under 3 hours; a record of another
// owner or too old is deleted at that read, one of another date stays. While the owner is not known (`setDraftOwner(null)`: the
// session is not read yet) nothing is read or written. Every storage call is in try/catch: blocked storage = the in-memory draft keeps working.
import type { FoodEstimate, FoodSlot } from "@/lib/api";
import type { PhotoBody } from "@/lib/photo";
import type { ConfirmItem } from "./EstimateConfirm";

export const DRAFT_TTL_MS = 3 * 60 * 60 * 1000;
export const DRAFT_STORAGE_KEY = "gc.food.draft";

/** Who the stored text belongs to: the session's username, "" on a server without logins, null = not known yet. */
let owner: string | null = null;

function removeStored(): void {
  try {
    window.localStorage.removeItem(DRAFT_STORAGE_KEY);
  } catch {
    // no storage: nothing to remove
  }
}

function writeStored(date: string, at: number, text: string): void {
  if (owner === null) return;
  try {
    window.localStorage.setItem(DRAFT_STORAGE_KEY, JSON.stringify({ v: 1, owner, date, at, text }));
  } catch {
    // no storage: the in-memory draft keeps working
  }
}

/** The date of the record, whoever made it; null without a readable one. */
function storedDate(): unknown {
  try {
    return (JSON.parse(window.localStorage.getItem(DRAFT_STORAGE_KEY) ?? "null") as { date?: unknown } | null)?.date ?? null;
  } catch {
    return null;
  }
}

/** The stored text if it is this owner's, this date's and under 3 hours old. A record of another date stays; any other is deleted. */
function readStored(date: string): { at: number; text: string } | null {
  if (owner === null) return null;
  try {
    const raw = window.localStorage.getItem(DRAFT_STORAGE_KEY);
    if (raw === null) return null;
    let rec: unknown = null;
    try {
      rec = JSON.parse(raw);
    } catch {
      rec = null;
    }
    const r = rec as { v?: unknown; owner?: unknown; date?: unknown; at?: unknown; text?: unknown } | null;
    if (
      r === null ||
      typeof r !== "object" ||
      r.v !== 1 ||
      r.owner !== owner ||
      typeof r.at !== "number" ||
      !(Date.now() - r.at < DRAFT_TTL_MS) ||
      typeof r.text !== "string" ||
      r.text.trim() === ""
    ) {
      removeStored();
      return null;
    }
    return r.date === date ? { at: r.at, text: r.text } : null;
  } catch {
    return null;
  }
}

export type AddMethod = "PLANNED" | "SEARCH" | "DESCRIBE" | "QUICK";

export interface AddDraft {
  date: string;
  /** Last change (ms); the draft expires 3 hours after it. */
  at: number;
  method: AddMethod | null;
  slot: FoodSlot | null;
  text: string;
  /** The photo only lives until its estimate request is answered (ADR 0029, F17.6): then it is null again. */
  photo: PhotoBody | null;
  /**
   * The unconfirmed estimate (confirm step) with the edits made to its items; `handled` = dropped names the person went to
   * fill in by hand ("{name} zelf invullen", F17.6): they leave the dropped line but the estimate stays.
   */
  estimate: { result: FoodEstimate; items: ConfirmItem[] | null; handled: string[] } | null;
}

/** Slot and method are only worth keeping together with kept input (F17.6; a guessed meal for later is fake data). */
export const hasKeptInput = (d: AddDraft): boolean => d.text.trim() !== "" || d.photo !== null || d.estimate !== null;

const empty = (date: string): AddDraft => ({ date, at: Date.now(), method: null, slot: null, text: "", photo: null, estimate: null });

let current: AddDraft | null = null;

/**
 * Called by AuthGate once the session is read (`authEnabled ? user?.username ?? null : ""`). A draft made before the owner
 * was known holds no text, so it is dropped to let the stored one be read on the next open.
 */
export function setDraftOwner(next: string | null): void {
  if (next === owner) return;
  owner = next;
  if (current !== null && !hasKeptInput(current)) current = null;
}

/** The kept input of the day the page left (F26.9): one, the newest wins; it comes back when the page shows that day again. */
let waiting: AddDraft | null = null;

const fresh = (d: AddDraft): boolean => Date.now() - d.at <= DRAFT_TTL_MS;

function fromStored(date: string): AddDraft {
  const stored = readStored(date);
  return stored ? { ...empty(date), at: stored.at, text: stored.text, method: "DESCRIBE" } : empty(date);
}

/** The text of `date` is gone from the one record; the text of the day that waits takes it back. */
function dropStored(date: string): void {
  if (storedDate() === date) removeStored();
  if (waiting !== null && fresh(waiting) && waiting.text.trim() !== "") writeStored(waiting.date, waiting.at, waiting.text);
}

/**
 * The draft of this date. Another date starts clean and the input of the day that was left waits for its own day (F26.9); an expired
 * draft is gone. A fresh page reads the stored text once (F26.5).
 */
export function draftFor(date: string): AddDraft {
  if (current === null) return (current = fromStored(date));
  if (current.date === date && fresh(current)) return current;
  const left = current;
  const back = waiting !== null && waiting.date === date ? waiting : null;
  if (left.date !== date && fresh(left) && hasKeptInput(left)) waiting = left;
  else {
    if (back !== null) waiting = null;
    if (!fresh(left) && left.text !== "") dropStored(left.date);
  }
  if (back !== null && fresh(back)) {
    current = back;
    if (back.text.trim() !== "") writeStored(date, back.at, back.text); // the other day may have taken the one record
  } else {
    if (back !== null) dropStored(date);
    current = fromStored(date); // a record of this date can still stand from before a reload
  }
  return current;
}

export function updateDraft(date: string, patch: Partial<Omit<AddDraft, "date" | "at">>): void {
  current = { ...draftFor(date), ...patch, at: Date.now() };
  if ("text" in patch) {
    if (current.text.trim() === "") dropStored(date);
    else writeStored(date, current.at, current.text);
  }
}

/** After a successful add: the input, the chosen meal and the method are gone from the draft (F17.6). */
export function clearInput(date: string): void {
  updateDraft(date, { text: "", photo: null, estimate: null, slot: null, method: null });
}

/** Logout ("Uitloggen" and "Overal uitloggen": the stored text goes too), and tests. The owner is forgotten. */
export function clearDraft(): void {
  current = null;
  waiting = null;
  owner = null;
  removeStored();
}
