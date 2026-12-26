// ADR 0048 R31 (#97) and §3: a server that does not answer is told in words for anyone. No dictionary string says "backend" or asks
// "draait hij" / "is it running"; the sentence and its hint are two sentences, once. Only a sentence an administrator reads on a set-up
// page about their own server may name the backend (listed below).
import { describe, expect, it } from "vitest";
import { plainError, loadError } from "@/lib/errors";
import { ApiError } from "@/lib/api";
import { setActiveLang, T } from "@/lib/i18n";

/** Every plain string of a dictionary with its path (functions are templates: their output is tested where they are used). */
function strings(node: unknown, path = "T()"): [string, string][] {
  if (typeof node === "string") return [[path, node]];
  if (node === null || typeof node !== "object") return [];
  return Object.entries(node as Record<string, unknown>).flatMap(([k, v]) => strings(v, `${path}.${k}`));
}

/** Set-up pages about the person's own server, read by its administrator: they may say "backend" (restart it after setting the key). */
const ADMIN_ONLY = new Set(["T().settings.keyEnv"]);

describe.each(["nl", "en"] as const)("%s: the unreachable words", (lang) => {
  const all = () => {
    setActiveLang(lang);
    return strings(T());
  };

  it("no string names the backend, except an admin's set-up sentence about their own server", () => {
    const hits = all().filter(([, text]) => /backend/i.test(text));
    const unlisted = hits.filter(([path, text]) => !ADMIN_ONLY.has(path) && !/GARMIN_PERSONAL_API_KEY/.test(text));
    expect(unlisted).toEqual([]);
  });

  it("no string asks whether the server runs", () => {
    const hits = all().filter(([, text]) => /draait (hij|die)|Controleer of (hij|die|de server) draait|is it running|that it is running|when it is running/i.test(text));
    // v2.errorCause is the iPhone twin's "can't reach your server" cause (no web component draws it) and is not in §3's table: reported to the lead, left as is
    expect(hits.filter(([path]) => path !== "T().v2.errorCause")).toEqual([]);
  });
});

describe("the words of ADR 0048 §3", () => {
  it.each([
    ["nl", "Kan de server niet bereiken.", "Probeer het zo nog eens.", "Kan de server niet bereiken. Je antwoorden staan er nog; probeer het zo nog eens."],
    ["en", "Can't reach the server.", "Try again in a moment.", "Can't reach the server. Your answers are still here; try again in a moment."],
  ] as const)("%s", (lang, sentence, hint, save) => {
    setActiveLang(lang);
    const down = new ApiError("x", null);
    expect(plainError(down, "x")).toBe(sentence);
    expect(loadError(down, "x")).toBe(`${sentence} ${hint}`); // the hint once, never doubled
    expect(loadError(new ApiError("x", 502), "x")).toBe(`${sentence} ${hint}`);
    expect(T().day.api.unreachableRunning).toBe(`${sentence} ${hint}`);
    expect(T().settings.unreachable).toBe(`${sentence} ${hint}`);
    expect(T().settings.unreachableLong).toBe(`${sentence} ${hint}`);
    expect(JSON.stringify(T())).toContain(save);
  });
});
