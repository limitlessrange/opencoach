// ADR 0049 section 2: how long your history and chats stay. Saving a period removes nothing by itself (the nightly job does); a shorter
// period is read as a preview first and saved only after a confirmation.
import { ApiError } from "@/lib/api";
import { json, send } from "@/lib/auth";
import { type Dict, activeLocale, T } from "@/lib/i18n";
import { fill } from "@/lib/planWords";

export type Group = "history" | "chats";
export type HistoryMonths = 12 | 24 | 60 | null;
export type ChatMonths = 3 | 12 | null;
export interface Retention {
  history: HistoryMonths;
  chats: ChatMonths;
}
export interface HistoryPreview {
  keepFrom: string;
  days: number;
  workouts: number;
}
export interface ChatsPreview {
  keepFrom: string;
  messages: number;
}
export interface Preview {
  history: HistoryPreview | null;
  chats: ChatsPreview | null;
}

/** The choices of each group, longest first (null = "Alles bewaren"). */
export const CHOICES: { [G in Group]: readonly Retention[G][] } = {
  history: [null, 60, 24, 12],
  chats: [null, 12, 3],
};

/** The server's code for a shorter period sent without `confirmed: true`. */
export const RETENTION_CONFIRM_REQUIRED = "RETENTION_CONFIRM_REQUIRED";

const bad = (status: number) => new ApiError(T().day.api.invalidResponse, status);

function readView(body: unknown, status: number): Retention {
  const { history, chats } = (body ?? {}) as { history?: unknown; chats?: unknown };
  if ((history === null || history === 12 || history === 24 || history === 60) && (chats === null || chats === 3 || chats === 12)) {
    return { history, chats };
  }
  throw bad(status);
}

/** GET /api/account/retention. */
export async function getRetention(): Promise<Retention> {
  const res = await send("/api/account/retention", { cache: "no-store" });
  return readView(await res.json().catch(() => null), res.status);
}

const isPreviewRow = (v: unknown, count: string): boolean =>
  v === null || (typeof v === "object" && typeof (v as Record<string, unknown>).keepFrom === "string" && typeof (v as Record<string, unknown>)[count] === "number");

/** GET /api/account/retention/preview: only the group asked for is sent; the answer holds numbers for it (an answer without them is no preview). */
export async function getPreview(group: Group, months: number): Promise<Preview> {
  const res = await send(`/api/account/retention/preview?${group}=${months}`, { cache: "no-store" });
  const body = (await res.json().catch(() => null)) as { history?: unknown; chats?: unknown } | null;
  const row = body?.[group];
  if (!body || row === null || row === undefined || !isPreviewRow(row, group === "history" ? "days" : "messages")) throw bad(res.status);
  if (group === "history" && typeof (row as Record<string, unknown>).workouts !== "number") throw bad(res.status);
  return { history: group === "history" ? (row as HistoryPreview) : null, chats: group === "chats" ? (row as ChatsPreview) : null };
}

/**
 * PUT /api/account/retention (ADR 0049 section 2.5): ONLY the group the person tapped. An absent key leaves the other choice as the server holds it
 * (a page open for a while must not put an old choice back, nor let one `confirmed` delete what nobody confirmed); null = keep everything.
 */
export async function putRetention(group: Group, value: number | null, confirmed: boolean): Promise<Retention> {
  const res = await send("/api/account/retention", json("PUT", { [group]: value, confirmed }));
  return readView(await res.json().catch(() => null), res.status);
}

/** A period became shorter: from "everything" (null) or from a larger number. Longer, equal and "everything" are not. */
export const isShorter = (stored: number | null, next: number | null): boolean => next !== null && (stored === null || next < stored);

/** "2025-12-22" -> "22 december 2025" / "22 December 2025": the client's long form. */
export const keepFromText = (iso: string): string =>
  new Intl.DateTimeFormat(activeLocale(), { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" }).format(new Date(`${iso}T12:00:00Z`));

/** "1 dag", "412 dagen" (the word follows the number in the sentence; with 1 the singular). */
const counted = (n: number, w: { one: string; other: string }): string => `${n} ${n === 1 ? w.one : w.other}`;

/**
 * The card's consequence sentence. The table's templates carry the plural word after `{days}` and `{workouts}`; with 1 the singular stands
 * there instead. The `...None` sentence stands when every number is 0.
 */
export function consequenceText(group: Group, preview: Preview, t: Dict["keep"]): string {
  const date = keepFromText((group === "history" ? preview.history : preview.chats)?.keepFrom ?? "");
  if (group === "history") {
    const h = preview.history;
    if (!h) return "";
    if (h.days === 0 && h.workouts === 0) return fill(t.confirm.historyNone, { date });
    return t.confirm.history
      .replace("{date}", date)
      .replace(`{days} ${t.unit.days.other}`, counted(h.days, t.unit.days))
      .replace(`{workouts} ${t.unit.workouts.other}`, counted(h.workouts, t.unit.workouts));
  }
  const c = preview.chats;
  if (!c) return "";
  if (c.messages === 0) return fill(t.confirm.chatsNone, { date });
  return t.confirm.chats.replace("{date}", date).replace("{messages}", counted(c.messages, t.unit.messages));
}

/** The row's value in Gegevens: nothing while loading or failed (null), "Alles bewaren" when both are off, else "Aangepast". */
export const rowValue = (r: Retention | null, t: Dict["keep"]): string | null => (r === null ? null : r.history === null && r.chats === null ? t.value.all : t.value.set);

function readRoutes(body: unknown, status: number): boolean {
  const on = (body as { on?: unknown } | null)?.on;
  if (typeof on !== "boolean") throw bad(status);
  return on;
}

/** GET /api/account/routes (ADR 0046 section 2.3) -> `{on}`. null when the server is older and has no such route (404 with no code): the row is then absent. */
export async function getRoutes(): Promise<boolean | null> {
  try {
    const res = await send("/api/account/routes", { cache: "no-store" });
    return readRoutes(await res.json().catch(() => null), res.status);
  } catch (err) {
    if (err instanceof ApiError && err.status === 404 && err.code === null) return null; // an older server answers 404 with no problem code; a coded 404 is something else
    throw err;
  }
}

/** PUT /api/account/routes: turning on sends `{"on":true}`; turning off sends `{"on":false,"confirmed":true}` (the person was asked first). */
export async function putRoutes(on: boolean): Promise<boolean> {
  const res = await send("/api/account/routes", json("PUT", on ? { on: true } : { on: false, confirmed: true }));
  return readRoutes(await res.json().catch(() => null), res.status);
}

export const choiceLabel = (v: number | null, t: Dict["keep"]): string => (v === null ? t.value.all : t.value[String(v) as "3" | "12" | "24" | "60"]);
