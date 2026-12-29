// ADR 0051 sections 6.3 and 9.2: the pure rules of the message about the week (lib/weekMessage.ts).
import { describe, expect, it } from "vitest";
import { registerDictionary, setActiveLang } from "@/lib/i18n";
import { nl } from "@/lib/i18n/nl";
import { dayWord, faceOf, firstAhead, glueClock, longRange, messageRows, planMeals, servedMessage } from "@/lib/weekMessage";
import { plain, weekFixture } from "./weekHarness";

const at = (iso: string) => ({ now: new Date(iso), today: iso.slice(0, 10) });
const NB = String.fromCharCode(0xa0);

describe("which message is served, and where", () => {
  it("next week's stands on a Sunday, this week's on a Monday; next week's first", () => {
    const none = weekFixture("none");
    expect(servedMessage(none, weekFixture("open"))?.place).toBe("sunday");
    expect(servedMessage(weekFixture("monday"), none)?.place).toBe("monday");
    expect(servedMessage(weekFixture("taken"), weekFixture("open"))?.face).toBe("open");
    expect(servedMessage(none, null)).toBeNull();
  });
  it("each fixture has the face of its state", () => {
    expect((["open", "open-rules", "monday", "taken", "skipped", "empty", "fixed", "fixed-one", "pause", "meals", "running", "none"] as const).map((n) => faceOf(weekFixture(n)))).toEqual(["open", "open", "open", "taken", "skipped", "open", "open", "open", "open", "open", null, null]);
  });
});

describe("the rows on a page that stays open", () => {
  it("on Tuesday the sessions of Monday are gone although the page still says Monday; the first to do is Tuesday's", () => {
    const clock = { now: new Date("2027-01-12T09:00:00"), today: "2027-01-11" };
    expect(messageRows(weekFixture("monday"), clock).map((r) => r.date)).toEqual(["2027-01-12", "2027-01-14", "2027-01-16"]);
    expect(firstAhead(weekFixture("taken"), clock)?.item.title).toBe("Basketbal");
  });
  it("a session that was done or skipped already is not 'the first session'", () => {
    const w = weekFixture("taken");
    const done = { ...w, days: w.days.map((d, i) => (i === 0 ? { ...d, workouts: d.workouts.map((x) => ({ ...x, status: "DONE" as const })) } : d)) };
    expect(firstAhead(done, at("2027-01-10T18:30:00"))?.date).toBe("2027-01-12");
  });
  it("counts the plan's meals, not a fixed one", () => {
    expect(planMeals(weekFixture("meals"))).toBe(2);
    expect(planMeals(weekFixture("open"))).toBe(0);
  });
});

describe("words", () => {
  const words = { today: "Vandaag", tomorrow: "Morgen" };
  it("the day of the first session: today, tomorrow, else the weekday, as inside a sentence", () => {
    registerDictionary("nl", nl);
    setActiveLang("nl");
    const c = at("2027-01-10T18:30:00");
    expect(["2027-01-10", "2027-01-11", "2027-01-13"].map((d) => dayWord(d, c, words))).toEqual(["vandaag", "morgen", "woensdag"]);
  });
  it("the range: one month once, two months both", () => {
    registerDictionary("nl", nl);
    setActiveLang("nl");
    expect(plain(longRange("2027-01-11", "2027-01-17"))).toBe("11 – 17 januari");
    expect(plain(longRange("2027-01-25", "2027-01-31"))).toBe("25 – 31 januari");
    expect(plain(longRange("2026-12-28", "2027-01-03"))).toBe("28 december – 3 januari");
  });
  it("a time never leaves the word before it", () => {
    expect(glueClock("Je eerste training is morgen om 18:00: Hardlopen.")).toBe(`Je eerste training is morgen om${NB}18:00: Hardlopen.`);
    expect(glueClock("Zondag 18:00")).toBe(`Zondag${NB}18:00`);
  });
  it("a dot stays with the word before it, so no line starts with one", () => {
    expect(glueClock("Van je coach · 18:05")).toBe(`Van je coach${NB}· 18:05`);
    expect(glueClock("Van je coach · zondag 18:05")).toBe(`Van je coach${NB}· zondag${NB}18:05`);
  });
});
