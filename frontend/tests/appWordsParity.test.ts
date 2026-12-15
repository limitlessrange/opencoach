// ADR 0028 items 8 and 9: the Gewicht and Instellingen words are the app's, verbatim. The strings live in the app's Kotlin
// dictionaries (not in an ADR table), so this test reads them from the source files. It FAILS (never skips) when a file
// is missing or a string is not found (retro 019 E3).
import { existsSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

const I18N = resolve(__dirname, "../../mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/i18n");
const read = (file: string) => readFileSync(resolve(I18N, file), "utf8");
const unescape = (s: string) => s.replace(/\\"/g, '"').replace(/\\\\/g, "\\").replace(/\\\$/g, "$");

/** Every `"key" to "value"` row of the app's word tables (the plan and food dictionaries) in file order: the first is the NL one, the second the EN one. */
function planRow(key: string): Record<Lang, string> {
  const hits = ["PlanDict.kt", "FoodDict.kt"].flatMap((file) =>
    existsSync(resolve(I18N, file)) ? [...read(file).matchAll(new RegExp(`"${key.replace(/\./g, "\\.")}" to "((?:[^"\\\\]|\\\\.)*)"`, "g"))].map((m) => unescape(m[1])) : [],
  );
  expect(hits.length, `the app's rows for ${key}`).toBe(2);
  return { nl: hits[0], en: hits[1] };
}

/** `name = "value"` (override val / named argument) in a dictionary file: NL object first, then EN. */
function named(file: string, name: string): Record<Lang, string> {
  const hits = [...read(file).matchAll(new RegExp(`\\b${name}\\s*=\\s*"((?:[^"\\\\]|\\\\.)*)"`, "g"))].map((m) => unescape(m[1]));
  expect(hits.length, `${file} values for ${name}`).toBe(2);
  return { nl: hits[0], en: hits[1] };
}

describe("ADR 0028 item 8: the Gewicht words are the app's PlanDict rows, verbatim", () => {
  const KEYS = ["weight.title", "weight.down", "weight.up", "weight.steady", "weight.toGoal", "weight.none", "weight.latest", "weight.atGoal", "weight.noTrend", "weight.noTrend.SHORT", "weight.noTrend.NOISY", "weight.goalRef", "weight.window", "weight.spoken"];
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: all ${KEYS.length} weight.* rows`, () => {
      const words = dictionaries[lang].week.words as Record<string, string>;
      for (const key of KEYS) expect(words[key], `${lang} ${key}`).toBe(planRow(key)[lang]);
    });
    it(`${lang}: the profile, pace, target and settings rows the page reuses`, () => {
      const words = { ...dictionaries[lang].week.words, ...dictionaries[lang].food.words } as Record<string, string>;
      for (const key of ["profile.weightGoal", "profile.weightGoalLine", "profile.pace", "profile.direction.LOSE", "profile.direction.HOLD", "target.paceLink", "target.history", "target.historyError", "target.loadError", "food.targetRow", "food.targetRow.GARMIN", "food.targetRow.NONE", "settings.loadError", "settings.coach", "settings.links", "settings.calendar", "settings.mealie"]) {
        expect(words[key], `${lang} ${key}`).toBe(planRow(key)[lang]);
      }
    });
  }
});

describe("ADR 0028 item 9: the Instellingen group words are the app's, verbatim", () => {
  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: Account, Coach, Koppelingen, Gegevens, Taal, Beheer, Over`, () => {
      const d = dictionaries[lang];
      expect(d.auth.account.title).toBe(named("AuthDict.kt", "account")[lang]);
      expect(d.week.words["settings.coach"]).toBe(planRow("settings.coach")[lang]);
      expect(d.week.words["settings.links"]).toBe(planRow("settings.links")[lang]);
      expect(d.settings.groups.data).toBe(named("V4Dict.kt", "data")[lang]);
      expect(d.common.language.title).toBe(named("SettingsDict.kt", "language")[lang]);
      expect(d.settings.groups.admin).toBe(adminGroup()[lang]);
      expect(d.settings.groups.about).toBe(named("SettingsDict.kt", "about")[lang]);
    });
    it(`${lang}: the Over rows (typeface, licence, copyright, privacy)`, () => {
      const g = dictionaries[lang].settings.groups;
      expect(g.font).toBe(named("SettingsDict.kt", "font")[lang]);
      expect(g.fontLicence).toBe(named("SettingsDict.kt", "fontLicence")[lang]);
      expect(g.fontCopyright).toBe(named("SettingsDict.kt", "fontCopyright")[lang]);
      expect(g.privacy).toBe(named("SettingsDict.kt", "privacy")[lang]);
    });
  }
});

/** `settings.adminGroup` is a redesign row (ADR 0024 section 6 table): read it from the ADR the app's parity test pins it to. */
function adminGroup(): Record<Lang, string> {
  const text = readFileSync(resolve(__dirname, "../../docs/adr/0024-app-redesign.md"), "utf8");
  const m = text.match(/^\| settings\.adminGroup \| (.+?) \| (.+?) \|$/m);
  expect(m, "settings.adminGroup row in ADR 0024 section 6").not.toBeNull();
  return { nl: m?.[1] ?? "", en: m?.[2] ?? "" };
}
