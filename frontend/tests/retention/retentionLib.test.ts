// ADR 0049 section 2: the client's reading of the contract, the "shorter" rule on the fixture's table, the sentence of the card.
import { beforeEach, describe, expect, it, vi } from "vitest";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { consequenceText, getPreview, getRetention, isShorter, keepFromText, putRetention, rowValue } from "@/lib/retention";
import { stubApi } from "../account/helpers";
import { fixture } from "./helpers";

const nl = () => dictionaries.nl.keep;
beforeEach(() => {
  setActiveLang("nl");
  vi.restoreAllMocks();
});

describe("isShorter and the fixture's needsConfirmation table", () => {
  for (const [i, c] of fixture.needsConfirmation.entries()) {
    it(`row ${i}: stored ${JSON.stringify(c.stored)} -> put ${JSON.stringify(c.put)} asks ${c.needed}`, () => {
      const asks = isShorter(c.stored.history, c.put.history) || isShorter(c.stored.chats, c.put.chats);
      expect(asks).toBe(c.needed);
    });
  }
});

describe("the calls", () => {
  it("getRetention reads both keys; a value the contract does not have is no answer", async () => {
    stubApi({ "GET /api/account/retention": () => Response.json(fixture.chosen) });
    await expect(getRetention()).resolves.toEqual({ history: 24, chats: 3 });
    stubApi({ "GET /api/account/retention": () => Response.json({ history: 7, chats: null }) });
    await expect(getRetention()).rejects.toThrow();
    stubApi({ "GET /api/account/retention": () => Response.json({ history: null }) });
    await expect(getRetention()).rejects.toThrow();
  });

  it("getPreview asks for the group tapped only", async () => {
    const fetch = stubApi({ "GET /api/account/retention/preview?chats=3": () => Response.json(fixture.preview) });
    await expect(getPreview("chats", 3)).resolves.toEqual({ history: null, chats: fixture.preview.chats });
    expect(fetch.mock.calls[0][0]).toBe("/api/account/retention/preview?chats=3");
  });

  it("putRetention sends only the tapped group and confirmed, exactly the fixture's put and putOneGroup", async () => {
    const fetch = stubApi({ "PUT /api/account/retention": () => Response.json({ history: 12, chats: null }) });
    await putRetention("history", 12, true);
    expect(JSON.parse(String((fetch.mock.calls[0][1] as RequestInit).body))).toEqual(fixture.put);
    for (const [i, c] of fixture.putOneGroup.entries()) {
      const group = "history" in c.put ? "history" : "chats";
      await putRetention(group, c.put[group] as number | null, c.put.confirmed as boolean);
      expect(JSON.parse(String((fetch.mock.calls[i + 1][1] as RequestInit).body))).toEqual(c.put);
    }
  });
});

describe("the words", () => {
  it("the row says 'Alles bewaren' when both are off, else 'Aangepast', and nothing while unknown", () => {
    expect(rowValue(fixture.everything, nl())).toBe(nl().value.all);
    expect(rowValue(fixture.chosen, nl())).toBe(nl().value.set);
    expect(rowValue({ history: null, chats: 3 }, nl())).toBe(nl().value.set);
    expect(rowValue(null, nl())).toBeNull();
  });

  it("the date is the long form of the language", () => {
    expect(keepFromText("2025-12-22")).toBe("22 december 2025");
    setActiveLang("en");
    expect(keepFromText("2025-12-22")).toMatch(/22 December 2025|December 22, 2025/);
  });

  it("history: plural numbers, then the singular with 1 and the 'None' sentence when every number is 0", () => {
    const t = nl();
    expect(consequenceText("history", fixture.preview, t)).toBe(
      "Alles van vóór 22 december 2025 wordt komende nacht verwijderd: nu 412 dagen en 130 trainingen. Daarna schuift die datum elke dag op. Records en vergelijkingen gaan dan alleen over wat er nog is.",
    );
    expect(consequenceText("history", fixture.previewHistoryOnly, t)).toContain("nu 1 dag en 1 training.");
    expect(consequenceText("history", { history: { keepFrom: "2025-12-22", days: 1, workouts: 5 }, chats: null }, t)).toContain("nu 1 dag en 5 trainingen.");
    expect(consequenceText("history", { history: { keepFrom: "2025-12-22", days: 0, workouts: 4 }, chats: null }, t)).toContain("nu 0 dagen en 4 trainingen.");
    expect(consequenceText("history", fixture.previewNothing, t)).toBe("Er is nu niets van vóór 22 december 2021. Vanaf nu wordt elke nacht verwijderd wat ouder is.");
  });

  it("chats: 'nu 210 berichten', 'nu 1 bericht' and the 'None' sentence", () => {
    const t = nl();
    expect(consequenceText("chats", fixture.preview, t)).toContain("nu 210 berichten.");
    expect(consequenceText("chats", { history: null, chats: { keepFrom: "2026-09-22", messages: 1 } }, t)).toContain("nu 1 bericht.");
    expect(consequenceText("chats", { history: null, chats: { keepFrom: "2026-09-22", messages: 0 } }, t)).toBe(
      "Er zijn nu geen berichten van vóór 22 september 2026. Vanaf nu wordt elke nacht verwijderd wat ouder is.",
    );
  });

  it("English: '1 day and 1 workout', '1 message'", () => {
    setActiveLang("en");
    const t = dictionaries.en.keep;
    expect(consequenceText("history", fixture.previewHistoryOnly, t)).toContain("now 1 day and 1 workout.");
    expect(consequenceText("history", fixture.preview, t)).toContain("now 412 days and 130 workouts.");
    expect(consequenceText("chats", { history: null, chats: { keepFrom: "2026-09-22", messages: 1 } }, t)).toContain("now 1 message.");
  });
});
