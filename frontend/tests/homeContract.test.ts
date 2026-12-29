import { describe, expect, it, vi } from "vitest";
import { ApiError, deleteBodyRating, getHome, NO_BODY_ENTRY, putBodyRating, putFollowUp } from "@/lib/api";
import { callEasy, callGo, callInsufficient, home, homeEmpty } from "./fixtures/home";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

describe("ADR 0009 home fixtures", () => {
  it("keep five signs in EffectMetric order on every call", () => {
    for (const c of [callEasy, callGo, callInsufficient]) {
      expect(c.signs.map((s) => s.metric)).toEqual(["HRV", "RESTING_HR", "SLEEP_SCORE", "SLEEP_DURATION", "BODY_BATTERY_AT_WAKE"]);
    }
  });
  it("INSUFFICIENT_DATA has no level and no reasons; the example call has at most 3 reasons", () => {
    expect(callInsufficient).toMatchObject({ level: null, reasons: [] });
    expect(callEasy.reasons.length).toBeLessThanOrEqual(3);
  });
  it("the all-null home has nothing logged", () => {
    expect(homeEmpty.body.open).toEqual([]);
  });
});

describe("home and body requests", () => {
  it("getHome reads /api/home", async () => {
    const f = vi.fn().mockResolvedValue(json(home));
    vi.stubGlobal("fetch", f);
    expect((await getHome()).date).toBe("2026-11-20");
    expect(f).toHaveBeenCalledWith("/api/home", { cache: "no-store" });
  });
  it("getHome reads an older server's answer that still has lastWorkout (#308)", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ ...home, lastWorkout: { workout: { activityId: 1 }, response: null, route: null } })));
    expect((await getHome()).date).toBe("2026-11-20");
  });
  it("putBodyRating sends the ADR body as JSON to the encoded part path", async () => {
    const f = vi.fn().mockResolvedValue(json(home.body));
    vi.stubGlobal("fetch", f);
    await putBodyRating("lower-back", "SORE", "MODERATE");
    expect(f).toHaveBeenCalledWith("/api/body/today/lower-back", {
      method: "PUT",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ kind: "SORE", severity: "MODERATE", tagActivityId: null }),
    });
  });
  it("putFollowUp targets /follow-up", async () => {
    const f = vi.fn().mockResolvedValue(json(home.body));
    vi.stubGlobal("fetch", f);
    await putFollowUp("lower-back", "GONE", 7);
    expect(f.mock.calls[0][0]).toBe("/api/body/today/lower-back/follow-up");
    expect(JSON.parse(f.mock.calls[0][1].body)).toEqual({ answer: "GONE", tagActivityId: 7 });
  });
  it("deleteBodyRating surfaces the ProblemDetail code", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(json({ code: NO_BODY_ENTRY }, 404)));
    await expect(deleteBodyRating("lower-back")).rejects.toMatchObject({ status: 404, code: NO_BODY_ENTRY });
    await expect(deleteBodyRating("lower-back")).rejects.toBeInstanceOf(ApiError);
  });
});
