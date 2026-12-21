import { describe, expect, it, vi } from "vitest";
import { ApiError, getDashboard, type DashboardDay, type Metric } from "@/lib/api";
import { dashboardInsufficient, dashboardNoData, dashboardOk } from "./fixtures/dashboard";

const ORDER = ["SLEEP", "HRV", "RESTING_HR", "BODY_BATTERY", "LOAD"];

function metrics(d: DashboardDay): Metric[] {
  return [
    d.sleep.score,
    d.sleep.duration,
    d.hrv.lastNight,
    d.bodyBattery.atWake,
    d.restingHeartRate,
    d.stress.average,
    d.activity.steps,
    d.activity.intensityMinutes,
  ];
}

describe.each([
  ["ok", dashboardOk],
  ["insufficient", dashboardInsufficient],
  ["no data", dashboardNoData],
])("fixture %s follows ADR 0004 section 4", (_, d) => {
  it("lists the five factors in contract order", () => {
    expect(d.readiness.factors.map((f) => f.key)).toEqual(ORDER);
  });

  it("has exactly 7 last7Days per metric, oldest first, ending on the dashboard date", () => {
    for (const m of metrics(d)) {
      expect(m.last7Days).toHaveLength(7);
      expect(m.last7Days.at(-1)?.date).toBe(d.date);
      expect([...m.last7Days.map((x) => x.date)].sort()).toEqual(m.last7Days.map((x) => x.date));
    }
  });

  it("has baseline28d.sd null exactly when baseline28d is invalid (P1)", () => {
    for (const m of metrics(d)) {
      expect(m.baseline28d.sd === null).toBe(!m.baseline28d.valid);
      if (m.baseline28d.sd !== null) expect(m.baseline28d.sd).toBeGreaterThanOrEqual(0);
      expect(m.baseline7d).not.toHaveProperty("sd");
    }
  });

  it("gives MISSING factors a null reference, value and contribution and effectiveWeight 0", () => {
    for (const f of d.readiness.factors.filter((x) => x.status === "MISSING")) {
      expect(f).toMatchObject({ reference: null, value: null, contribution: null, effectiveWeight: 0 });
      expect(f.missingReason).not.toBeNull();
    }
  });

  it("computes each OK contribution from the unrounded share (R2): round1(weight / coverage * subScore)", () => {
    const round1 = (x: number) => Math.round(x * 10 + 1e-9) / 10; // HALF_UP (R1)
    for (const f of d.readiness.factors.filter((x) => x.status === "OK")) {
      expect(f.contribution).toBe(round1((f.weight / d.readiness.coverage) * (f.subScore ?? Number.NaN)));
    }
  });

  it("only reports a score when status is OK", () => {
    const ok = d.readiness.status === "OK";
    expect(d.readiness.score !== null).toBe(ok);
    expect(d.readiness.band !== null).toBe(ok);
  });
});

describe("dashboardOk readiness arithmetic", () => {
  it("score is the rounded sum of contributions", () => {
    const sum = dashboardOk.readiness.factors.reduce((s, f) => s + (f.contribution ?? 0), 0);
    expect(Math.round(sum)).toBe(dashboardOk.readiness.score);
  });
});

describe("getDashboard", () => {
  it("calls /api/dashboard without a date, and with ?date= when given", async () => {
    const fetchFn = vi.fn().mockImplementation(
      () => Promise.resolve(new Response(JSON.stringify(dashboardOk), { status: 200 })),
    );
    vi.stubGlobal("fetch", fetchFn);
    await expect(getDashboard()).resolves.toEqual(dashboardOk);
    await getDashboard("2026-11-18");
    expect(fetchFn.mock.calls.map((c) => c[0])).toEqual([
      "/api/dashboard",
      "/api/dashboard?date=2026-11-18",
    ]);
  });

  it("turns a 400 INVALID_DATE into an ApiError with the status", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: "INVALID_DATE" }), { status: 400 })),
    );
    await expect(getDashboard("2099-01-01")).rejects.toMatchObject({ status: 400 });
    await expect(getDashboard("2099-01-01")).rejects.toBeInstanceOf(ApiError);
  });
});
