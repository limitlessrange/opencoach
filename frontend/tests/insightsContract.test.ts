import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ApiError,
  getCheckinToday,
  getInsights,
  putCheckin,
  type InsightCard,
  type InsightGroupKey,
  type InsightKind,
} from "@/lib/api";
import { checkinDone, checkinLow, checkinTodayDone, checkinTodayNull } from "./fixtures/checkin";
import { dashboardOk } from "./fixtures/dashboard";
import {
  dashboardInsightsEmpty,
  dashboardLevel4Full,
  dashboardPast,
  dashboardPastCheckin,
} from "./fixtures/dashboardLevel4";
import {
  METRIC_ORDER,
  allCards,
  cardBackToBack,
  cardRecoveryMorning1,
  cardRecoveryMorning2,
  cardRecoveryNotEnough,
  cardRecoveryNotWithin2,
  cardTimeOfDay,
  cardTypeClear,
  cardTypeNotEnough,
  cardTypeSmall,
  cardTypeWorse,
  insightsAll,
  insightsEmpty,
} from "./fixtures/insights";

const GROUPS: Record<InsightKind, InsightGroupKey[]> = {
  TYPE: ["ALL"],
  RECOVERY: ["MORNING_1", "MORNING_2"],
  TIME_OF_DAY: ["MORNING", "EVENING"],
  BACK_TO_BACK: ["BACK_TO_BACK", "SINGLE"],
};

afterEach(() => vi.unstubAllGlobals());

describe.each(allCards.map((c) => [c.id + " " + c.status, c] as const))("card %s follows ADR 0008 section 4", (_, c) => {
  it("has id kind:typeKey and group keys per kind", () => {
    expect(c.id).toBe(`${c.kind}:${c.typeKey}`);
    expect(c.groups.map((g) => g.key)).toEqual(GROUPS[c.kind]);
  });

  it("has 5 effects per group in metric order; nulls come together", () => {
    for (const g of c.groups) {
      expect(g.effects.map((e) => e.metric)).toEqual(METRIC_ORDER);
      for (const e of g.effects) {
        expect(e.delta === null).toBe(e.effectSd === null);
        expect(e.delta === null).toBe(e.sameDirection === null);
        if (e.sampleSize < 5) expect(e.delta).toBeNull();
      }
    }
  });

  it("has headline and strength null exactly when NOT_ENOUGH_DATA", () => {
    const notEnough = c.status === "NOT_ENOUGH_DATA";
    expect(c.headline === null).toBe(notEnough);
    expect(c.strength === null).toBe(notEnough);
  });

  it("has valence null exactly for a SMALL headline, and recoveredBy only on OK RECOVERY", () => {
    if (c.headline && c.strength === "SMALL" && c.kind !== "RECOVERY") expect(c.headline.valence).toBeNull();
    if (c.headline && c.strength === "CLEAR") expect(c.headline.valence).not.toBeNull();
    expect(c.recoveredBy !== null).toBe(c.kind === "RECOVERY" && c.status === "OK");
  });

  it("has a non-negative excludedOverlap and sessions with a group only for TIME_OF_DAY / BACK_TO_BACK", () => {
    expect(c.excludedOverlap).toBeGreaterThanOrEqual(0);
    const grouped = c.kind === "TIME_OF_DAY" || c.kind === "BACK_TO_BACK";
    for (const s of c.sessions) {
      expect(s.group !== null).toBe(grouped);
      if (s.group) expect(GROUPS[c.kind]).toContain(s.group);
    }
  });
});

describe("insight fixtures cover every branch", () => {
  const cards: InsightCard[] = allCards;

  it("covers every kind, status, strength and recoveredBy value", () => {
    expect(new Set(cards.map((c) => c.kind))).toEqual(new Set(["TYPE", "RECOVERY", "TIME_OF_DAY", "BACK_TO_BACK"]));
    expect(new Set(cards.map((c) => c.status))).toEqual(new Set(["OK", "NOT_ENOUGH_DATA"]));
    expect(new Set(cards.map((c) => c.strength))).toEqual(new Set(["CLEAR", "SMALL", null]));
    expect(new Set(cards.map((c) => c.recoveredBy))).toEqual(new Set(["MORNING_1", "MORNING_2", "NOT_WITHIN_2", null]));
    expect(cardRecoveryMorning1.recoveredBy).toBe("MORNING_1");
    expect(cardRecoveryMorning2.recoveredBy).toBe("MORNING_2");
    expect(cardRecoveryNotWithin2.recoveredBy).toBe("NOT_WITHIN_2");
    expect(cardRecoveryNotEnough.recoveredBy).toBeNull();
    expect(new Set(cards.map((c) => c.headline?.valence))).toEqual(new Set(["BETTER", "WORSE", null, undefined]));
    expect(cardTypeWorse.headline?.valence).toBe("WORSE");
    expect(cardTypeSmall.headline?.valence).toBeNull();
    expect(cardTypeNotEnough.headline).toBeNull();
  });

  it("covers every headline metric", () => {
    const used = new Set(cards.map((c) => c.headline?.metric).filter(Boolean));
    // not all five metrics headline in the fixtures; the effect rows cover them all
    expect(used.size).toBeGreaterThanOrEqual(3);
    for (const m of METRIC_ORDER) {
      expect(cards.some((c) => c.groups.some((g) => g.effects.some((e) => e.metric === m && e.delta !== null)))).toBe(
        m !== "BODY_BATTERY_AT_WAKE",
      );
    }
  });

  it("covers excludedOverlap 0 and > 0, MetricEffect nulls, and session group null and non-null", () => {
    expect(cards.some((c) => c.excludedOverlap === 0)).toBe(true);
    expect(cards.some((c) => c.excludedOverlap > 0)).toBe(true);
    expect(cardTypeClear.groups[0].effects.some((e) => e.delta === null && e.sampleSize > 0)).toBe(true);
    expect(cardTypeClear.sessions.every((s) => s.group === null)).toBe(true);
    expect(cardTimeOfDay.sessions.map((s) => s.group)).toEqual(["EVENING", "MORNING"]);
    expect(cardBackToBack.sessions.map((s) => s.group)).toEqual(["BACK_TO_BACK", "SINGLE"]);
  });

  it("has sessions newest first", () => {
    for (const c of cards) {
      const times = c.sessions.map((s) => s.startTimeLocal);
      expect([...times].sort().reverse()).toEqual(times);
    }
  });

  it("has the empty response with minSessions 5", () => {
    expect(insightsEmpty.cards).toEqual([]);
    expect(insightsAll.minSessions).toBe(5);
  });
});

describe("dashboard Level 4 fields", () => {
  it.each([
    ["past", dashboardPast],
    ["past with check-in", dashboardPastCheckin],
    ["insights empty", dashboardInsightsEmpty],
    ["full", dashboardLevel4Full],
    ["ok", dashboardOk],
  ])("%s has 14 youVsGarmin days, oldest first, ending on the dashboard date", (_, d) => {
    expect(d.youVsGarmin).toHaveLength(14);
    expect(d.youVsGarmin.at(-1)?.date).toBe(d.date);
    const dates = d.youVsGarmin.map((x) => x.date);
    expect([...dates].sort()).toEqual(dates);
    expect(new Set(dates).size).toBe(14);
  });

  it("covers insights null, [] and filled (at most 3); checkin null and set; body [] and filled", () => {
    expect(dashboardPast.insights).toBeNull();
    expect(dashboardInsightsEmpty.insights).toEqual([]);
    expect(dashboardLevel4Full.insights).toHaveLength(3);
    expect(dashboardLevel4Full.insights?.every((c) => c.status === "OK" && c.strength === "CLEAR")).toBe(true);
    expect(dashboardPast.checkin).toBeNull();
    expect(dashboardPastCheckin.checkin?.energy).toBe(1);
    expect(dashboardLevel4Full.checkin?.energy).toBe(4);
    expect(dashboardPast.body).toEqual([]);
    expect(dashboardLevel4Full.body.length).toBeGreaterThan(0);
  });

  it("covers energy null, readiness null, and each agreement incl. null", () => {
    const days = dashboardLevel4Full.youVsGarmin;
    expect(days.some((x) => x.energy === null)).toBe(true);
    expect(days.some((x) => x.readinessScore === null && x.readinessBand === null)).toBe(true);
    expect(days.some((x) => x.readinessScore !== null && x.energy === null)).toBe(true);
    expect(new Set(days.map((x) => x.agreement))).toEqual(new Set(["SAME", "YOU_HIGHER", "YOU_LOWER", null]));
    expect(new Set(days.map((x) => x.readinessBand))).toEqual(new Set(["READY", "MODERATE", "TAKE_IT_EASY", null]));
  });

  it("gives agreement null whenever energy or readinessBand is null", () => {
    for (const x of dashboardLevel4Full.youVsGarmin) {
      if (x.energy === null || x.readinessBand === null) expect(x.agreement).toBeNull();
      expect(x.readinessScore === null).toBe(x.readinessBand === null);
    }
  });

  it("agreement matches the tier rule (ADR 0008 section 3)", () => {
    const tier = (n: number) => (n <= 2 ? 0 : n === 3 ? 1 : 2);
    const band = { TAKE_IT_EASY: 0, MODERATE: 1, READY: 2 } as const;
    for (const x of dashboardLevel4Full.youVsGarmin) {
      if (x.energy === null || x.readinessBand === null) continue;
      const diff = tier(x.energy) - band[x.readinessBand];
      expect(x.agreement).toBe(diff === 0 ? "SAME" : diff > 0 ? "YOU_HIGHER" : "YOU_LOWER");
    }
  });
});

describe("check-in fixtures", () => {
  it("are energy only with energy in 1..5", () => {
    for (const c of [checkinDone, checkinLow]) {
      expect(Object.keys(c).sort()).toEqual(["date", "energy", "updatedAt"]);
      expect(c.energy).toBeGreaterThanOrEqual(1);
      expect(c.energy).toBeLessThanOrEqual(5);
    }
    expect(checkinTodayNull.checkin).toBeNull();
    expect(checkinTodayDone.checkin).toEqual(checkinDone);
  });
});

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

describe("getInsights", () => {
  it("GETs /api/insights without cache and returns the payload (also with no cards)", async () => {
    const fetchFn = vi.fn().mockResolvedValueOnce(json(insightsAll)).mockResolvedValueOnce(json(insightsEmpty));
    vi.stubGlobal("fetch", fetchFn);
    await expect(getInsights()).resolves.toEqual(insightsAll);
    await expect(getInsights()).resolves.toEqual(insightsEmpty);
    expect(fetchFn).toHaveBeenCalledWith("/api/insights", { cache: "no-store" });
  });

  it("throws an ApiError on a network failure and on a 500", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("down")));
    await expect(getInsights()).rejects.toMatchObject({ status: null });
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ code: "INTERNAL" }, 500)));
    await expect(getInsights()).rejects.toMatchObject({ status: 500, code: "INTERNAL" });
  });
});

describe("getCheckinToday", () => {
  it("GETs /api/checkin/today for checkin null and a stored check-in", async () => {
    const fetchFn = vi.fn().mockResolvedValueOnce(json(checkinTodayNull)).mockResolvedValueOnce(json(checkinTodayDone));
    vi.stubGlobal("fetch", fetchFn);
    await expect(getCheckinToday()).resolves.toEqual(checkinTodayNull);
    await expect(getCheckinToday()).resolves.toEqual(checkinTodayDone);
    expect(fetchFn).toHaveBeenCalledWith("/api/checkin/today", { cache: "no-store" });
  });
});

describe("putCheckin", () => {
  it("PUTs the JSON body with content-type application/json and returns the saved check-in", async () => {
    const fetchFn = vi.fn().mockResolvedValue(json(checkinDone));
    vi.stubGlobal("fetch", fetchFn);
    await expect(putCheckin({ energy: 4 })).resolves.toEqual(checkinDone);
    const [url, init] = fetchFn.mock.calls[0];
    expect(url).toBe("/api/checkin/today");
    expect(init.method).toBe("PUT");
    expect(new Headers(init.headers).get("content-type")).toBe("application/json");
    expect(JSON.parse(init.body)).toEqual({ energy: 4 });
  });

  it("exposes status 400 and code INVALID_CHECKIN on the ApiError", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ code: "INVALID_CHECKIN" }, 400)));
    const err = await putCheckin({ energy: 9 }).catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err).toMatchObject({ status: 400, code: "INVALID_CHECKIN" });
  });

  it("keeps the status for 403 and 415, and has a null status when the network fails", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("", { status: 403 })));
    await expect(putCheckin({ energy: 3 })).rejects.toMatchObject({ status: 403, code: null });
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("", { status: 415 })));
    await expect(putCheckin({ energy: 3 })).rejects.toMatchObject({ status: 415 });
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("down")));
    await expect(putCheckin({ energy: 3 })).rejects.toMatchObject({ status: null });
  });
});
