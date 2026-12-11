import type { History, HistoryDay, HistoryDays } from "@/lib/api";

// /api/history (ADR 0013) fixtures: one entry per date ending at the server's today, oldest first; today's bands.

const iso = (end: string, back: number) => {
  const d = new Date(`${end}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() - back);
  return d.toISOString().slice(0, 10);
};

/** A deterministic series: HRV wobbles around 60 and drops to 46 on the last night (the mock's "−12 ms"). */
export function history(days: HistoryDays = 7, end = "2026-11-20", overrides: Partial<HistoryDay> = {}): History {
  const list: HistoryDay[] = Array.from({ length: days }, (_, k) => {
    const i = days - 1 - k;
    const last = i === 0;
    return {
      date: iso(end, i),
      readinessScore: last ? 66 : 70 + (k % 5),
      readinessBand: last ? "MODERATE" : "MODERATE",
      readinessStatus: "OK",
      sleepScore: last ? 64 : 72 + (k % 4),
      sleepSeconds: 26_700,
      hrv: last ? 46 : 58 + (k % 6),
      restingHr: last ? 55 : 50 + (k % 3),
      bodyBatteryAtWake: last ? 52 : 70 + (k % 5),
      loadRatio: 1.05,
      ...(last ? overrides : {}),
    };
  });
  return {
    from: list[0].date,
    to: list[list.length - 1].date,
    days: list,
    bands: {
      SLEEP: { status: "BELOW", low: 66, high: 82, source: "SD28", nightsNeeded: null },
      HRV: { status: "BELOW", low: 52, high: 71, source: "SD28", nightsNeeded: null },
      RESTING_HR: { status: "ABOVE", low: 48, high: 54, source: "SD28", nightsNeeded: null },
      BODY_BATTERY: { status: "BELOW", low: 60, high: 85, source: "SD28", nightsNeeded: null },
      LOAD: { status: "IN_RANGE", low: 0.8, high: 1.3, source: "SAFE_RANGE", nightsNeeded: null },
    },
  };
}

/** A history whose bands are still warming up (ADR 0011): no band, no word. */
export function historyWarming(days: HistoryDays = 7, end = "2026-11-20"): History {
  const h = history(days, end);
  const warm = { status: "WARMING_UP" as const, low: null, high: null, source: null, nightsNeeded: 6 };
  return { ...h, bands: { SLEEP: warm, HRV: warm, RESTING_HR: warm, BODY_BATTERY: warm, LOAD: { ...warm, nightsNeeded: null, status: "NO_DATA" } } };
}

/** True for a history request path. */
export const isHistory = (path: string) => path.startsWith("/api/history");
export const historyDays = (path: string): HistoryDays => Number(new URLSearchParams(path.split("?")[1] ?? "").get("days") ?? 28) as HistoryDays;
