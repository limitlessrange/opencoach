// The decisions of "Gegeten en verbrand" (design D98, ADR 0022 F37) in the pure module lib/burned.ts.
import { beforeEach, describe, expect, it } from "vitest";
import type { TargetHistory } from "@/lib/api";
import { barMax, dayView, defaultMonday, isStacked, meanOf, neighbours, resolveMonday, showsBurned, weekDays, weekLabel, wordKind } from "@/lib/burned";
import { plainText } from "@/lib/food";
import { makeF } from "@/lib/foodWords";
import { setActiveLang } from "@/lib/i18n";
import { nl } from "@/lib/i18n/nl";
import { makeW } from "@/lib/planWords";
import { aDay, burnedAnswer, endingOn } from "./burnedFixtures";

const f = makeF(nl);
const w = makeW(nl);
beforeEach(() => setActiveLang("nl"));
// no-break spaces read as spaces; the word joiner (U+2060, a break after the en dash) reads as nothing
const plain = (s: string) => plainText(s).replaceAll(String.fromCharCode(0x2060), "");
const wk = (from: string, countedDays = 7, meanBalanceKcal: number | null = -300) => ({ from, countedDays, meanBalanceKcal });

describe("which section Gewicht shows (design 1; acceptance 1)", () => {
  const ok: TargetHistory = { days: [aDay("2026-12-08"), aDay("2026-12-09")], weeks: [wk("2026-12-07")] };

  it("a burned value, an eaten value and a week: Gegeten en verbrand; the mode not known yet lets the answer decide", () => {
    expect(showsBurned(ok, false)).toBe(true);
    expect(showsBurned(ok, null)).toBe(true);
    expect(showsBurned(burnedAnswer(), null)).toBe(true);
  });

  it("a mode known to be without a Garmin: the chart, whatever the answer holds", () => {
    expect(showsBurned(ok, true)).toBe(false);
  });

  it("an older server (no burned fields, no weeks) reads as null and empty: the chart", () => {
    const old = { days: ok.days.map(({ date, intakeKcal, complete, weightAvg7Kg, expenditureKcal, source, targetKcal }) => ({ date, intakeKcal, complete, weightAvg7Kg, expenditureKcal, source, targetKcal })) };
    expect(showsBurned(old, null)).toBe(false);
  });

  it("weeks empty or absent: the chart", () => {
    expect(showsBurned({ days: ok.days, weeks: [] }, false)).toBe(false);
    expect(showsBurned({ days: ok.days }, false)).toBe(false);
  });

  it("no burnedKcal in any day: the chart", () => {
    expect(showsBurned({ ...ok, days: ok.days.map((d) => ({ ...d, burnedKcal: null })) }, false)).toBe(false);
  });

  it("no intakeKcal in any day: the chart", () => {
    expect(showsBurned({ ...ok, days: ok.days.map((d) => ({ ...d, intakeKcal: null })) }, false)).toBe(false);
  });
});

describe("the word of a day, first match wins (design 2, the table of 8)", () => {
  const last = "2026-12-09";
  const word = (over: Parameters<typeof aDay>[1], isToday = false) => wordKind(aDay("2026-12-08", over), isToday);

  it("1: the last day of the answer is today, whatever it holds", () => {
    expect(word({ balanceKcal: -500 }, true)).toBe("today");
    expect(dayView(f, aDay(last, { balanceKcal: null }), true, 3000)).toMatchObject({ word: "vandaag loopt nog", eatenOpen: true, burnedOpen: true });
  });

  it("2: nothing eaten and nothing burned: no data, two dashes", () => {
    const v = dayView(f, aDay("2026-12-08", { intakeKcal: null, burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null, complete: false }), false, 3000);
    expect(v).toMatchObject({ kind: "none", word: "geen gegevens", eaten: "—", burned: "—", eatenPct: null, burnedPct: null, canOpen: false });
  });

  it("3 and 4: below 100 either way (also 0) is 'ongeveer gelijk', from 100 on the number and its direction", () => {
    for (const b of [-99, 0, 99]) expect(word({ balanceKcal: b }), String(b)).toBe("even");
    expect(dayView(f, aDay("2026-12-08", { balanceKcal: -100 }), false, 3000).word).toBe("100 minder");
    expect(dayView(f, aDay("2026-12-08", { balanceKcal: 100 }), false, 3000).word).toBe("100 meer");
    expect(dayView(f, aDay("2026-12-08", { balanceKcal: 1020 }), false, 3000)).toMatchObject({ kind: "over", strong: true });
    expect(dayView(f, aDay("2026-12-08", { balanceKcal: 99 }), false, 3000).word).toBe("ongeveer gelijk");
  });

  it("5: nothing eaten, burned known: 'niets opgeschreven'", () => {
    expect(word({ intakeKcal: null, balanceKcal: null })).toBe("noFood");
  });

  it("6: not complete: 'niet volledig' (the words of the old chart's lane), the eaten bar open", () => {
    const v = dayView(f, aDay("2026-12-08", { complete: false, balanceKcal: null }), false, 3000);
    expect(v).toMatchObject({ kind: "incomplete", word: "niet volledig", eatenOpen: true, burnedOpen: false });
  });

  it("7: nothing burned: 'niets van Garmin', no burned bar, it cannot open", () => {
    const v = dayView(f, aDay("2026-12-08", { burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null }), false, 3000);
    expect(v).toMatchObject({ kind: "noGarmin", word: "niets van Garmin", burned: "—", burnedPct: null, canOpen: false });
  });

  it("8: both numbers, complete, no difference (yesterday before the watch uploaded): 'wacht op Garmin', the burned bar open", () => {
    const v = dayView(f, aDay("2026-12-08", { balanceKcal: null }), false, 3000);
    expect(v).toMatchObject({ kind: "waiting", word: "wacht op Garmin", strong: false, burnedOpen: true, eatenOpen: false, canOpen: true });
  });

  it("an incomplete day with nothing burned says incomplete before nothing-from-Garmin", () => {
    expect(word({ complete: false, burnedKcal: null, balanceKcal: null })).toBe("incomplete");
  });
});

describe("no client arithmetic (acceptance 2)", () => {
  it("the difference on screen is the field of the answer, not eaten minus burned", () => {
    // 2000 - 2400 = -400, but the server says -123 (e.g. rounded from other numbers): -123 is what is shown
    const v = dayView(f, aDay("2026-12-08", { intakeKcal: 2000, burnedKcal: 2400, balanceKcal: -123 }), false, 3000);
    expect(v.word).toBe("123 minder");
    expect(plain(v.first ?? "")).toBe("123 kcal minder gegeten dan verbrand.");
  });

  it("without a difference in the answer none is made up from two known numbers", () => {
    const v = dayView(f, aDay("2026-12-08", { intakeKcal: 2000, burnedKcal: 2400, balanceKcal: null }), false, 3000);
    expect(v.first).toBeNull();
    expect(v.word).toBe("wacht op Garmin");
  });

  it("opened, -99 reads '99 kcal minder ...' and 0 'Evenveel ...'", () => {
    expect(plain(dayView(f, aDay("2026-12-08", { balanceKcal: -99 }), false, 3000).first ?? "")).toBe("99 kcal minder gegeten dan verbrand.");
    expect(dayView(f, aDay("2026-12-08", { balanceKcal: 0 }), false, 3000).first).toBe("Evenveel gegeten als verbrand.");
    expect(plain(dayView(f, aDay("2026-12-08", { balanceKcal: 100 }), false, 3000).first ?? "")).toBe("100 kcal meer gegeten dan verbrand.");
  });

  it("eaten with decimals is rounded for show only", () => {
    expect(dayView(f, aDay("2026-12-08", { intakeKcal: 2562.4 }), false, 3000).eaten).toBe("2.562");
  });

  it("the mean is the field of the week; null (under 4 counted days) is never a lead, 3 counted days no lead, 4 the lead", () => {
    const few = meanOf(f, wk("2026-11-30", 3, null));
    expect(few?.kind).toBe("few");
    expect(plain(few?.kind === "few" ? few.text : "")).toBe("Nog geen gemiddelde. Dagen die meetellen: 3 van de 4 die nodig zijn.");
    const four = meanOf(f, wk("2026-11-30", 4, -280));
    expect(four).toMatchObject({ kind: "lead" });
    expect(plain(four?.kind === "lead" ? `${four.lead} ${four.tail}` : "")).toBe("280 kcal minder gegeten dan verbrand, gemiddeld per dag over de 4 dagen die meetellen");
  });

  it("S6: every space inside '{n} van de 4' is non-breaking, so the count never splits across lines", () => {
    const nbsp = String.fromCharCode(0xa0);
    const few = meanOf(f, wk("2026-11-30", 2, null));
    expect(few?.kind === "few" ? few.text : "").toContain(["2", "van", "de", "4"].join(nbsp));
  });

  it("a mean below 100 either way is 'Ongeveer evenveel' with its own tail", () => {
    for (const m of [-99, 0, 99]) expect(meanOf(f, wk("2026-11-30", 5, m)), String(m)).toMatchObject({ kind: "lead", lead: "Ongeveer evenveel" });
    const e = meanOf(f, wk("2026-11-30", 5, 99));
    expect(plain(e?.kind === "lead" ? e.tail : "")).toBe("gegeten als verbrand, gemiddeld per dag over de 5 dagen die meetellen");
    const hundred = meanOf(f, wk("2026-11-30", 5, 100));
    expect(plain(hundred?.kind === "lead" ? hundred.lead : "")).toBe("100 kcal meer");
  });

  it("a day or a week of the answer without a week entry has no mean line", () => {
    expect(meanOf(f, null)).toBeNull();
  });
});

describe("the week on screen (design 2; acceptance 3)", () => {
  it("an answer that ends on a Monday opens on last week; on every other day on the running week", () => {
    const h = burnedAnswer(); // ends Wednesday 2026-12-09
    expect(defaultMonday(h.days)).toBe("2026-12-07");
    expect(defaultMonday(endingOn(h, "2026-12-07").days)).toBe("2026-11-30"); // Monday: yesterday is last week's Sunday
    expect(defaultMonday(endingOn(h, "2026-12-08").days)).toBe("2026-12-07"); // Tuesday
    expect(defaultMonday(endingOn(h, "2026-12-13").days)).toBe("2026-12-07"); // Sunday
  });

  it("a picked week that is no longer listed falls back to the default week", () => {
    const h = burnedAnswer();
    expect(resolveMonday("2026-11-23", h)).toBe("2026-11-23");
    expect(resolveMonday("2026-01-05", h)).toBe("2026-12-07");
    expect(resolveMonday(null, h)).toBe("2026-12-07");
  });

  it("the oldest week has no earlier week and the newest no later one (that button is hidden)", () => {
    const h = burnedAnswer();
    expect(neighbours(h, "2026-10-19")).toEqual({ prev: null, next: "2026-10-26" });
    expect(neighbours(h, "2026-12-07")).toEqual({ prev: "2026-11-30", next: null });
  });

  it("the running week has rows only up to today: days still to come get none", () => {
    const h = burnedAnswer();
    expect(weekDays(h, "2026-12-07").map((d) => d.date)).toEqual(["2026-12-07", "2026-12-08", "2026-12-09"]);
    expect(weekDays(h, "2026-11-30")).toHaveLength(7);
  });

  it("the week label: the running week and the one before name themselves, older weeks are the range alone", () => {
    const h = burnedAnswer();
    expect(plain(weekLabel(f, w, h, "2026-12-07"))).toBe("Deze week · 7 – 13 dec");
    expect(plain(weekLabel(f, w, h, "2026-11-30"))).toBe("Vorige week · 30 nov – 6 dec");
    expect(plain(weekLabel(f, w, h, "2026-11-23"))).toBe("23 – 29 nov");
  });

  it("one scale for the whole answer: the highest eaten or burned number is 100 %, so a length means the same in every week", () => {
    const h = burnedAnswer();
    expect(barMax(h)).toBe(3547);
    const lastWeek = dayView(f, h.days.find((d) => d.date === "2026-12-01")!, false, barMax(h));
    const early = dayView(f, h.days.find((d) => d.date === "2026-11-01")!, false, barMax(h));
    expect(early.burnedPct).toBeCloseTo(100, 5);
    expect(lastWeek.burnedPct).toBeCloseTo((2480 / 3547) * 100, 5);
  });

  it("a null is no bar (never a bar of 0)", () => {
    const v = dayView(f, aDay("2026-12-08", { intakeKcal: null, balanceKcal: null }), false, 3000);
    expect(v.eatenPct).toBeNull();
    expect(v.eaten).toBe("—");
  });
});

describe("opening a day and the spoken row (design 2, 5)", () => {
  it("resting or active unknown: the two lines give way to the 'not known' line", () => {
    expect(dayView(f, aDay("2026-12-08", { burnedRestingKcal: null, burnedActiveKcal: null }), false, 3000).parts).toBeNull();
    const parts = dayView(f, aDay("2026-12-08", { burnedRestingKcal: 1741, burnedActiveKcal: 1049 }), false, 3000).parts;
    expect(parts && [plain(parts.resting), plain(parts.active)]).toEqual(["1.741 kcal", "1.049 kcal"]);
  });

  it("a row is spoken as weekday and date in full, eaten, burned, then the first line of the open day", () => {
    const v = dayView(f, aDay("2026-12-07", { intakeKcal: 2210, burnedKcal: 2630, balanceKcal: -420 }), false, 3000);
    expect(plain(v.spoken)).toBe("Maandag 7 december. Gegeten 2.210 kcal, verbrand 2.630 kcal. 420 kcal minder gegeten dan verbrand.");
  });

  it("a null part is left out, and without a difference the row's word ends the sentence with a capital", () => {
    const v = dayView(f, aDay("2026-12-04", { burnedKcal: null, burnedRestingKcal: null, burnedActiveKcal: null, balanceKcal: null }), false, 3000);
    expect(plain(v.spoken)).toBe("Vrijdag 4 december. Gegeten 2.000 kcal. Niets van Garmin.");
  });
});

describe("stacked rows (design 5)", () => {
  it("below 18rem of the section's own width, with Grote letters below 26rem; an unmeasured width is not stacked", () => {
    expect(isStacked(287, 16, false)).toBe(true);
    expect(isStacked(288, 16, false)).toBe(false);
    expect(isStacked(400, 16, false)).toBe(false);
    expect(isStacked(415, 16, true)).toBe(true);
    expect(isStacked(416, 16, true)).toBe(false);
    expect(isStacked(0, 16, true)).toBe(false);
  });

  it("the thresholds follow the root font size (a bigger text setting stacks earlier)", () => {
    expect(isStacked(330, 20, false)).toBe(true);
    expect(isStacked(330, 16, false)).toBe(false);
  });
});
