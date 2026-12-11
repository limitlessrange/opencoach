import { describe, expect, it } from "vitest";
import { CALL_LINE, callLine, callShort, reasonText } from "@/lib/call";
import type { CallReason, CallLevel } from "@/lib/api";
import { callEasy, callGo, callInsufficient } from "../fixtures/home";

const ctx = { level: "EASY" as CallLevel | null, today: "2026-11-20" };
const r = (x: Partial<CallReason> & Pick<CallReason, "code">): CallReason => ({ effect: "LIMITS", cap: null, ...x });

describe("the call's one line", () => {
  it.each([
    ["GO", "A good day to train hard."],
    ["NORMAL", "Train as planned."],
    ["EASY", "Move today, but keep it easy."],
    ["REST", "Take a rest day."],
  ] as const)("%s reads %s", (level, text) => {
    expect(CALL_LINE[level]).toBe(text);
    expect(callLine({ status: "OK", level })).toBe(text);
  });

  it("INSUFFICIENT_DATA says so", () => {
    expect(callLine(callInsufficient)).toBe("Not enough data for a call yet.");
    expect(callShort(callInsufficient)).toBe("No call yet");
  });

  it("gives short labels", () => {
    expect(callShort(callEasy)).toBe("Easy day");
    expect(callShort(callGo)).toBe("Good to go");
  });

  it("the reasons of the fixtures read in plain words, in the order given, never Garmin or AI", () => {
    const easy = callEasy.reasons.map((x) => reasonText(x, { level: "EASY", today: "2026-11-20" }));
    expect(easy[0]).toBe("Sleep was 1 h 48 min short (6:12 against your usual 8:00)");
    expect(easy[1]).toBe("Your lower back is still sore (since Thu)");
    expect(easy[2]).toBe("Readiness is high (85), so moving is fine; hard efforts can wait");
    const go = callGo.reasons.map((x) => reasonText(x, { level: "GO" }));
    expect(go).toEqual(["Your recovery signs are in line with your usual", "Readiness is high (85)"]);
    expect([...easy, ...go].join(" ")).not.toMatch(/Garmin|\bAI\b|insight/i);
  });
});

describe("reason wording per code", () => {
  it("SIGN_WORSE per metric, from value/usual/delta", () => {
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "SLEEP_DURATION", value: 22320, usual: 28800, delta: -6480 }), ctx)).toBe("Sleep was 1 h 48 min short (6:12 against your usual 8:00)");
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "HRV", value: 52, usual: 58, delta: -6 }), ctx)).toBe("HRV was 6 ms below your usual (52 against 58)");
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "RESTING_HR", value: 51, usual: 48, delta: 3 }), ctx)).toBe("Resting heart rate was 3 bpm above your usual (51 against 48)");
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "SLEEP_SCORE", value: 70, usual: 80, delta: -10 }), ctx)).toBe("Sleep score was 10 below your usual (70 against 80)");
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "BODY_BATTERY_AT_WAKE", value: 40, usual: 60, delta: -20 }), ctx)).toBe("Body Battery at wake was 20 below your usual (40 against 60)");
  });
  it("SIGN_WORSE with absent value/usual/delta falls back to a plain line", () => {
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "SLEEP_DURATION" }), ctx)).toBe("Sleep was short");
    expect(reasonText(r({ code: "SIGN_WORSE", metric: "HRV" }), ctx)).toBe("HRV was below your usual");
  });
  it("COMPLAINT: kind, severity, since (weekday, date after a week, today), trend", () => {
    const base = { code: "COMPLAINT", part: "lower-back", kind: "SORE", severity: "MODERATE", since: "2026-11-18", trend: null } as const;
    expect(reasonText(r(base), ctx)).toBe("Your lower back is still sore (since Wed)");
    expect(reasonText(r({ ...base, kind: "STIFF", severity: "MILD" }), ctx)).toBe("Your lower back is still a little stiff (since Wed)");
    expect(reasonText(r({ ...base, kind: "PAIN", severity: "BAD" }), ctx)).toBe("Your lower back still hurts a lot (since Wed)");
    expect(reasonText(r({ ...base, trend: "WORSE" }), ctx)).toBe("Your lower back is still sore, and it got worse (since Wed)");
    expect(reasonText(r({ ...base, since: "2026-11-05" }), ctx)).toBe("Your lower back is still sore (since 5 Nov)");
    expect(reasonText(r({ ...base, since: "2026-11-20" }), ctx)).toBe("Your lower back is sore (since today)");
    expect(reasonText(r({ ...base, part: "gastrocnemius-left" }), { level: "EASY" })).toBe("Your left upper calf is still sore (since Wed)");
  });
  it("LOAD_HIGH, ENERGY_LOW, HARD_YESTERDAY, with and without optional fields", () => {
    expect(reasonText(r({ code: "LOAD_HIGH", ratio: 1.42 }), ctx)).toBe("Your training load has been high lately (1.42 times your usual, safe up to 1.3)");
    expect(reasonText(r({ code: "LOAD_HIGH" }), ctx)).toBe("Your training load has been high lately");
    expect(reasonText(r({ code: "ENERGY_LOW", energy: 1 }), ctx)).toBe("You said your energy is low (1 of 5)");
    expect(reasonText(r({ code: "ENERGY_LOW" }), ctx)).toBe("You said your energy is low");
    expect(reasonText(r({ code: "HARD_YESTERDAY", activityId: 1, typeKey: "running", aerobicTrainingEffect: 4.3, anaerobicTrainingEffect: 1.2 }), ctx)).toBe("Yesterday's running was a hard session (aerobic training effect 4.3)");
    expect(reasonText(r({ code: "HARD_YESTERDAY", activityId: 1, typeKey: "strength_training", aerobicTrainingEffect: null, anaerobicTrainingEffect: 3.1 }), ctx)).toBe("Yesterday's strength training was a hard session (anaerobic training effect 3.1)");
    expect(reasonText(r({ code: "HARD_YESTERDAY", activityId: 1, typeKey: null }), ctx)).toBe("Yesterday's session was a hard session");
  });
  it("READINESS: limiting, supporting under easy, supporting elsewhere", () => {
    expect(reasonText(r({ code: "READINESS", effect: "LIMITS", cap: "EASY", score: 38, band: "TAKE_IT_EASY" }), ctx)).toBe("Readiness is low (38)");
    expect(reasonText(r({ code: "READINESS", effect: "LIMITS", cap: "NORMAL", score: 62, band: "MODERATE" }), { level: "NORMAL" })).toBe("Readiness is moderate (62)");
    expect(reasonText(r({ code: "READINESS", effect: "SUPPORTS", score: 85, band: "READY" }), ctx)).toBe("Readiness is high (85), so moving is fine; hard efforts can wait");
    expect(reasonText(r({ code: "READINESS", effect: "SUPPORTS", score: 85, band: "READY" }), { level: "NORMAL" })).toBe("Readiness is high (85), so moving is fine; hard efforts can wait");
    expect(reasonText(r({ code: "READINESS", effect: "SUPPORTS", score: 85, band: "READY" }), { level: "GO" })).toBe("Readiness is high (85)");
    expect(reasonText(r({ code: "READINESS", effect: "SUPPORTS", score: 85, band: "READY" }), { level: "REST" })).toBe("Readiness is high (85)");
    expect(reasonText(r({ code: "READINESS", effect: "SUPPORTS" }), ctx)).toBe("Readiness is available");
  });
  it("ALL_IN_LINE has no fields", () => {
    expect(reasonText(r({ code: "ALL_IN_LINE", effect: "SUPPORTS" }), ctx)).toBe("Your recovery signs are in line with your usual");
  });
});
