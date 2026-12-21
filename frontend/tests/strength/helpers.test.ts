import { describe, expect, it } from "vitest";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { adviceChange, adviceHead, adviceTitle, decodeKey, exerciseHref, exerciseLabel, formatKg, humanise, validateSettings } from "@/lib/strength";
import { fixtures } from "./helpers";

const COMMON = ["BENCH_PRESS", "SHOULDER_PRESS", "ROW", "PULL_UP", "DEADLIFT", "SQUAT", "LUNGE", "CURL", "TRICEPS_EXTENSION", "LATERAL_RAISE", "CALF_RAISE", "HIP_RAISE", "PLANK", "CRUNCH"];
const FIXTURE_CODES = ["BENCH_PRESS", "DUMBBELL_BENCH_PRESS", "ROW", "DUMBBELL_ROW", "SQUAT", "GOBLET_SQUAT", "PLANK"];

describe("exercise labels", () => {
  it.each(["nl", "en"] as const)("%s has a label for the common categories and every code in the fixtures", (lang) => {
    for (const code of [...COMMON, ...FIXTURE_CODES]) expect(dictionaries[lang].strength.exercise[code], code).toBeTruthy();
  });

  it("humanises a code without a table entry", () => {
    expect(humanise("DUMBBELL_BENCH_PRESS")).toBe("Dumbbell bench press");
    expect(humanise("SOME_NEW.THING")).toBe("Some new thing");
    expect(exerciseLabel(dictionaries.en.strength, "TOTAL_BODY", "TURKISH_GET_UP")).toBe("Turkish get up");
    expect(exerciseLabel(dictionaries.en.strength, "TOTAL_BODY", null)).toBe("Total body");
    // A code that happens to be an Object.prototype key is not a table hit.
    expect(exerciseLabel(dictionaries.en.strength, "CONSTRUCTOR", null)).toBe("Constructor");
  });

  it("prefers the name over the category", () => {
    expect(exerciseLabel(dictionaries.nl.strength, "BENCH_PRESS", "DUMBBELL_BENCH_PRESS")).toBe("Dumbbell bench press");
  });
});

describe("kg and keys", () => {
  it("formats kg without trailing zeros, in the active language, null as an em dash", () => {
    setActiveLang("nl");
    expect([formatKg(18), formatKg(17.5), formatKg(17.25), formatKg(null)]).toEqual(["18", "17,5", "17,25", "—"]);
    setActiveLang("en");
    expect(formatKg(17.5)).toBe("17.5");
  });

  it("round-trips a key through the URL", () => {
    expect(exerciseHref("BENCH_PRESS.DUMBBELL_BENCH_PRESS")).toBe("/workouts/strength/BENCH_PRESS.DUMBBELL_BENCH_PRESS");
    expect(decodeKey(encodeURIComponent("A B/C"))).toBe("A B/C");
    expect(decodeKey("%E0%A4%A")).toBe("%E0%A4%A");
  });
});

describe("settings bounds (ADR 0015 section 5)", () => {
  const ok = { repLow: "8", repHigh: "12", sets: "3", stepKg: "2" };
  it("accepts the edges", () => {
    expect(validateSettings({ repLow: "1", repHigh: "50", sets: "10", stepKg: "0,25" }).value).toEqual({ repLow: 1, repHigh: 50, sets: 10, stepKg: 0.25 });
    expect(validateSettings({ ...ok, repLow: "12" }).value?.repLow).toBe(12);
    expect(validateSettings({ ...ok, stepKg: "20" }).value?.stepKg).toBe(20);
  });
  it("rejects outside them", () => {
    expect(validateSettings({ ...ok, repHigh: "7" }).errors).toEqual({ repHigh: true });
    expect(validateSettings({ ...ok, sets: "0" }).errors).toEqual({ sets: true });
    expect(validateSettings({ ...ok, stepKg: "0.3" }).errors).toEqual({ stepKg: true });
    expect(validateSettings({ repLow: "x", repHigh: "", sets: "", stepKg: "" }).value).toBeNull();
  });
});

describe("advice copy", () => {
  it("UPDATE_WORKOUT names the workout and both weights", () => {
    setActiveLang("nl");
    expect(adviceHead(dictionaries.nl.strength, fixtures.overview.advice[0])).toBe("Werk ‘Kracht Blok 1 - Dag B’ bij");
    expect(adviceChange(dictionaries.nl.strength, fixtures.overview.advice[0])).toBe("Dumbbell bench press 18 → 20 kg");
    expect(adviceTitle(dictionaries.nl.strength, fixtures.overview.advice[0])).toBe("Werk ‘Kracht Blok 1 - Dag B’ bij: Dumbbell bench press 18 → 20 kg");
  });

  it("ADD_WEIGHT starts with a capital: the exercise name opens its own line", () => {
    expect(adviceHead(dictionaries.nl.strength, fixtures.overview.advice[1])).toBe("Volgende keer zwaarder");
    expect(adviceChange(dictionaries.nl.strength, fixtures.overview.advice[1])).toBe("Goblet squat 16 → 18 kg");
  });
});

describe("exercise names (word rule: English as in Garmin's library, the same in both languages)", () => {
  it("NL and EN use the same names, never half translated", () => {
    expect(dictionaries.nl.strength.exercise).toEqual(dictionaries.en.strength.exercise);
    expect(dictionaries.nl.strength.exercise.PULL_UP).toBe("Pull-up");
  });
});
