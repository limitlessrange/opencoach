// ADR 0022 F17.3: unsent add-flow input survives closing and reopening the panel (a module variable). It belongs to ONE
// date and lives at most 3 hours; another date, a successful add, "Opnieuw beschrijven", removing the photo and logging
// out clear it.
//
// ADR 0022 F26 (B9): the describe TEXT (and its date) is also kept in localStorage `gc.food.draft`, so a reload does not
// lose it. STORED: exactly {v, owner, date, at, text}. NEVER STORED: the photo (no bytes, base64 or path; ADR 0029 P3), an
// estimate or its edited rows, the search words, the Snel form, the chosen meal or the method. The record is read once
// (when nothing is in memory) and used only for the same owner, the same date and under 3 hours; any other record is
// deleted at that read. While the owner is not known (`setDraftOwner(null)`: the session is not read yet) nothing is read
// or written. Every storage call is in try/catch: blocked storage = the in-memory draft keeps working.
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

/** The stored text if it is this owner's, this date's and under 3 hours old; else null and the record is deleted. */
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
      r.date !== date ||
      typeof r.at !== "number" ||
      !(Date.now() - r.at < DRAFT_TTL_MS) ||
      typeof r.text !== "string" ||
      r.text.trim() === ""
    ) {
      removeStored();
      return null;
    }
    return { at: r.at, text: r.text };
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
export const hasKeptInput = (d: AddDraft): boolean => d.text !== "" || d.photo !== null || d.estimate !== null;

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

/** The draft of this date; another date or an expired draft starts clean. A fresh page reads the stored text once (F26.5). */
export function draftFor(date: string): AddDraft {
  if (current === null) {
    const stored = readStored(date);
    current = stored ? { ...empty(date), at: stored.at, text: stored.text, method: "DESCRIBE" } : empty(date);
  } else if (current.date !== date || Date.now() - current.at > DRAFT_TTL_MS) {
    if (current.text !== "") removeStored();
    current = empty(date);
  }
  return current;
}

export function updateDraft(date: string, patch: Partial<Omit<AddDraft, "date" | "at">>): void {
  current = { ...draftFor(date), ...patch, at: Date.now() };
  if ("text" in patch) {
    if (current.text.trim() === "") removeStored();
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
  owner = null;
  removeStored();
}
