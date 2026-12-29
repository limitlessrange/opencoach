import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";

// #139: nobody sees a raw no-break space (U+00A0) in code; type it as `String.fromCharCode(0xa0)`. These files still hold one, because the
// tools that edit this repo cannot match the character. Clean a file when you rewrite it, and take it off the list; never add one.
const rawSpacesPending = [
  "components/body/BodyMap.tsx",
  "components/food/foodRow.ts",
  "components/settings/EnergySettings.tsx",
  "components/status/VerdictHeader.tsx",
  "components/status/VerloopView.tsx",
  "components/strength/LatestSessions.tsx",
  "components/week/Day.tsx",
  "components/workouts/WorkoutList.tsx",
  "lib/food.ts",
  "lib/i18n/{en,nl}/{status,strength,workouts}.ts",
  "lib/planWords.ts",
  "lib/status.ts",
  "lib/strength.ts",
  "tests/energy/settings.test.tsx",
  "tests/food/{Carbs,FoodDraft,FoodMacros,FoodTarget,PaceSetting}.test.tsx",
  "tests/status/{TodayGoal,TodayView,behindLead,pages,verloopSports}.test.tsx",
  "tests/strength/{StrengthView,dutch,pins}.test.tsx",
  "tests/week/{Occurrences,Today,planWeek}.test.tsx",
  "tests/week/fixtures.ts",
  "tests/weigh/WeighDays.test.tsx",
  "tests/workouts/pace.test.tsx",
];

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  {
    ignores: rawSpacesPending,
    rules: {
      "no-irregular-whitespace": [
        "error",
        { skipStrings: false, skipTemplates: false, skipJSXText: false, skipComments: false, skipRegExps: false },
      ],
    },
  },
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
  ]),
]);

export default eslintConfig;
