# Backlog batch 10 brief: the fixed meal's items get their macros from the coach

- Status: **binding brief** (architect, 2026-12-07). Source: owner Q2 (a) of `docs/design/v4/batch9.md` (lines 256-284),
  chosen 2026-12-06 and again 2026-12-07; `docs/next-levels.md` Batch 9 open item "Next batch: the fixed-meal editor asks
  the coach for an item's macros".
- Ruling (the source; this file only says who does what, where and in which order): ADR 0022 **F34** ("Laat de coach
  schatten" for an item of a fixed meal), with in-place pointers in §0, §7, §10 and F32.1. Builds on F15, F21, F28.7,
  **F32**, **F33.1**.
- **Schema:** none (the fixed meals stay in `coach_profile.fixed_meals`, V27; the save is the existing profile PUT).
- **REST:** one new endpoint, `POST /api/food/estimate-macros` (F34.2, payload there). Stateless, stores nothing, no new
  error code. Everything else unchanged.
- **Words** (delegation.md Words rule): one new ADR 0022 §10 row, `food.fixedItems.notEstimated`; the rest reuses
  existing rows (F34.7). Designer sign-off of G1-G3 (F34.7) before the clients start.
- **Owner state reproduced** (delegation.md "An item from the owner's real use"; shapes and counts only, never values):

| Item | Scenario | Before (today's code) | After |
|---|---|---|---|
| F34 web | `tools/fixtures/fixed-meal-gap`: the `usage-eten` fixed breakfast (3 items) with `Banaan` kcal-only (105 kcal, protein, carbs, fat null), as the owner's fixed-meal item without macros; `POST_food_estimate-macros.json` 200 `{proteinG 1.2, carbsG 24.3, fatG 0.4, alcoholG null, filled [proteinG, carbsG, fatG]}` (4 x 1.2 + 4 x 24.3 + 9 x 0.4 = 105.6) | Settings › Coach › Vaste maaltijden › the breakfast: Banaan's line shows only "105 kcal", nothing says what is missing, no way to fill it | the marker "alleen calorieën" and "Laat de coach schatten" under Banaan; a tap fills the three, the line, the total and "De coach vulde aan wat ontbrak" show |
| F34 web | `tools/fixtures/fixed-meal-gap-refused`: the profile of `fixed-meal-gap`; the POST answers `{ "$status": 422, "$body": { "code": "MACROS_NOT_ESTIMATED" } }` | (no link) | the link goes, "De coach kon dit niet goed schatten." |
| F34 app | `mobile/shared/src/commonTest/fixtures/fixed-meals-profile-gap.json` (same shape) + `adr22-item-macro-estimate.json` (same 200) | as web | as web |
| F34 server | core fakes: an ESTIMATE-shaped item `Banaan, 1 portie` | 404 (no route) | 200 fill, nothing stored |

## Order and parallelism

The Mac allows at most two agents at once and one heavy job (CLAUDE.md "Machine resources"); builders run only their
changed test classes; the lead runs the full verification once, serially, on the merged tree.

0. **Gates (lead, before the briefs).** G1: commit these docs; every brief names the ADR SHA. G2: the designer signs off
   F34.7's G1-G3 (one new row; the marker and link in the editor with the spoken `{name}, …`; the daily-limit tail in
   Settings). G3: the lead runs `node tools/words.mjs docs/adr/0022-food-log-and-target.md --section 10 …` for both
   clients (web `frontend/lib/i18n`, app `FoodDict.kt`; the same invocation as batch 9's F32 rows) and commits it, so
   both builders start with green parity (web `foodWordsParity.test.tsx`; app `FoodWordsParityTest`, jvmTest). G4: the
   owner's answers to Q1-Q2 or acceptance of the recommendations; neither blocks the build as ruled.
1. **B-food** (`backend-implementer`), alone.
2. **Review of B-food** (`reviewer`, `model: opus`: a REST contract). Its contract rulings go into F34 before step 3.
3. **W** (`frontend-implementer`). The client tests mock the API, so W needs the contract and fixtures, not the server;
   it still starts only after step 2 (delegation.md "Contract-first, pipelined").
4. **A** (`mobile-implementer`), after W's hand-back; W's `reviewer` (sonnet) may run beside A (it only reads).
5. **A's review** (`reviewer`, sonnet). **Design review** (`ui-ux-designer`, F34.6) on web, then app, one at a time.
   One combined fix list per client; one fix round each (the builder that built it, resumed).
6. **Merge order:** B-food, W, A. Then the full verification on the merged tree (backend, frontend, mobile rows of
   CLAUDE.md, one after another), CI on the integration branch and main through `publish` (delegation.md "To main"),
   the stack smoke as in batch 9. A client on an older server: the POST answers 404 without a code; the link goes
   silently (F34.6f (e)).

## B-food (`backend/`, backend-implementer), ADR 0022 F34 (server)

**Read first:** ADR 0022 §0, §2 S1, §7, F3, F9, F15.1-F15.2, F21.1, F32 (all), **F34**; `MacroFill.kt`,
`FoodMacroEstimate.kt`, `FoodEstimateService.kt:103-125`, `NutritionValidator.kt:6-19`, `FoodController.kt:72-140`,
`ApiExceptionHandler.kt:204-230`; `agent-os/standards/backend/rest-api.md`, `testing/test-levels.md` "Safety invariants".
**Files:** `core/.../food/MacroFill.kt`, `core/.../food/FoodMacroEstimate.kt`, `app/.../web/FoodController.kt` (the
route and its body class next to `MacroEstimateBody`; the response reuses `MacroEstimateResponse`), tests:
`core/.../food/MacroFillTest.kt`, `core/.../food/FoodMacroEstimateTest.kt`, `app/.../food/FoodEstimateEndToEndTest.kt`
(where F32's end-to-end cases live), `app/.../web/CrossUserIsolationTest.kt` (the `ALLOW_LIST` row).
**Contract:** F34.2 (path, body, 200 shape, errors, check order) and F34.3 (`NutritionCandidate` functions on
`MacroFill`; the entry functions keep their signatures and delegate; `FoodMacroEstimate.estimateItem`) are fixed.
`FoodEstimateService` and `ApiExceptionHandler` are not changed. The model text is exactly F34.4.
**Acceptance:** F34.10's core and app tests green with the names given; every existing F32 test unchanged and green
(the refactor keeps behaviour); the item property test ≥ 1000 cases; with `eligible(item)` returning true always,
`an item with every macro known or a blank name is MACROS_KNOWN and makes no model call` fails; the model fake records
exactly `Banaan, 1 portie` for the fixture item.
**Verify with** (one heavy job: the app classes, after the `ps` check of CLAUDE.md in a separate call):
`cd backend && ./gradlew :core:test --tests '*MacroFillTest' --tests '*FoodMacroEstimateTest' --rerun --max-workers=2 --console=plain > /tmp/b10-core.log 2>&1; echo exit=$?`
then `cd backend && ./gradlew :app:test --tests '*FoodEstimateEndToEndTest' --tests '*CrossUserIsolationTest' --rerun --max-workers=2 --console=plain > /tmp/b10-app.log 2>&1; echo exit=$?`
(Docker down = "app tests did not run"). Counts from the test XMLs.
**Out of scope:** any client; the profile PUT; F32's entry route; PLANNED entries (F34.5); the coach's tools.
**Lead:** named in the spawn brief.

## Web (`frontend/`, frontend-implementer), ADR 0022 F34 (client)

**Read first:** ADR 0022 F15.9, F18, F28.7, F32.5-F32.6, F33.1, **F34** (6, 7, 10); `FixedMealsGroup.tsx` (all),
`lib/fixedMeals.ts:51-69, :131-134`, `lib/food.ts:280-303`, `components/food/Entries.tsx:107-256` (F32's link, busy,
errors and focus as built), `DescribePane.tsx:29-33`, `lib/api.ts:3419-3420`; `agent-os/standards/frontend/`
(api-layer, ui-states, design-anti-patterns); `tools/fixtures/README.md`.
**Files:** `frontend/lib/api.ts` (`estimateItemMacros(item, language)` next to `estimateMacros`, same `MacroEstimate`
type and `ESTIMATE_TIMEOUT_MS`), `frontend/lib/fixedMeals.ts` (pure: eligibility, the item sent, applying an answer to
the row's base), `frontend/lib/food.ts` (the item variant of `entryMacroNote` / `missingMacros`),
`frontend/components/settings/FixedMealsGroup.tsx`, `frontend/components/settings/coach-settings.css` (only if needed),
tests `frontend/tests/food/FixedMealItems.test.tsx` (+ `FixedMeals.test.tsx` for the lib helpers), fixtures
`tools/fixtures/fixed-meal-gap/`, `tools/fixtures/fixed-meal-gap-refused/` and a "Backlog batch 10" section at the end
of `tools/fixtures/README.md` (append only).
**Contract:** F34.2's request and response; F34.6 is the behaviour; words only from F34.7 (no client-only strings).
**Acceptance:** F34.10's client cases green and red on the pre-change code (quote one revert per group); lint and
typecheck clean.
**Verify with:** `cd frontend && npx vitest run tests/food/FixedMealItems.test.tsx tests/food/FixedMeals.test.tsx tests/foodWordsParity.test.tsx > /tmp/b10-web.log 2>&1; echo exit=$?`,
`npm run lint`, `npm run typecheck` (no `npm run build` and no screenshots: the lead and the designer, serially).
**Out of scope:** `mobile/`, `backend/`, the Eten pages, F32's editor, other settings groups.

## App (`mobile/`, mobile-implementer), ADR 0022 F34 (client)

**Read first:** ADR 0022 F18, F28.7, F32.5-F32.6, F33.1, **F34** (6, 7, 10); `SettingsForms.kt:688-751`
(`FixedMealForm`), `FixedMealPages.kt:93-197`, `FixedMealItems.kt`, `FoodForms.kt:612` (`DescribeProbe`) and `:700-760`
(F32's estimate as built), `FoodText.kt:209-215`, `:791-806`, `CoachStore.kt:49-51`, `GarminCoachApi.kt:575-590`;
`mobile/README.md`.
**Files:** `mobile/shared/.../api/GarminCoachApi.kt` (`estimateItemMacros(item, language)` next to `estimateMacros`, the
estimate timeout), `mobile/shared/.../state/SettingsForms.kt` (`FixedMealForm`: per-row link state, one request at a
time, fill into the row's base, problem, focus target; availability from `CoachStore.profile` and `.connection`),
`mobile/shared/.../text/FixedMealItems.kt` (pure: eligibility, the item sent, the marker, the error words and whether the
link stays), `mobile/ui/.../screens/settings/FixedMealPages.kt` (`FixedItemsSection`), tests
`mobile/shared/src/commonTest/kotlin/dev/garmincoach/mobile/FixedMealsTest.kt`,
`mobile/ui/src/jvmTest/.../FixedMealsUiTest.kt`, `.../snapshot/FixedMealSnapshotTest.kt` (the gap editor before and
after a fill, default and AX5), fixtures `fixed-meals-profile-gap.json`, `adr22-item-macro-estimate.json`.
**Contract:** as web. Test names without "," (Kotlin/Native rejects them, retro 017): write F34.10's names with "and".
**Acceptance:** as web; snapshots reviewed by the designer; a simulator walk (T3 device tools) of
`node tools/fixture-server.mjs --scenario fixed-meal-gap` (Settings › Coach › Vaste maaltijden › the breakfast, tap the
link under Banaan), else "Not verified".
**Verify with** (first `df -h /`, under 15 GiB free: prune your own build output or report; the `ps` check in a separate
call): `cd mobile && ./gradlew :shared:jvmTest --tests '*FixedMealsTest' :ui:jvmTest --tests '*FixedMealsUiTest' --tests '*FixedMealSnapshotTest' --max-workers=2 --console=plain -Dorg.gradle.jvmargs=-Xmx6g > /tmp/b10-app.log 2>&1; echo exit=$?`.
The full mobile build (iOS targets included) is the lead's, once, on the merged tree.
**Out of scope:** `frontend/`, `backend/`, the Eten editor (F32), other settings pages, the Swift shell (a needed Swift
change = stop and report).

## Design review (ui-ux-designer)

On the builders' commits, one client at a time: web Settings › Coach › Vaste maaltijden with `fixed-meal-gap` (the
breakfast opened: marker and link under Banaan; after a tap: the filled line, the total, the estimated line) and
`fixed-meal-gap-refused` (the new row), at 320, 360 and 1440, light and dark; app the same editor from the snapshots,
default and AX5. Check the anti-pattern list and F34.6e's focus. A word change goes back to the architect.

## Owner questions (each with a recommendation; the rest is ruled)

- **Q1 (F34.5): the 6 items already logged without macros.** Saving the fixed meal fills only the meal; what you
  already logged keeps its numbers. (a) Leave them (ruled): from the next breakfast on the macros are there; the old
  days only show "eiwit onbekend". (b) A one-off when you save: also fill the empty macros of today's entries from this
  meal (same item, only empty fields). (c) Also the earlier days. **Recommendation: (a)**: a day's macros steer no
  target (the target and its learning read calories only), the coach looks at today's protein only, and (c) rewrites the
  past (F15.9). (b) is a small follow-up if the half-logged day bothers you.
- **Q2 (F34.6f): typing an item's protein, carbs and fat yourself in the fixed-meal editor.** When the coach cannot
  estimate an item, the editor now says so and offers nothing else. (a) Not now (ruled): the editor stays amounts only
  (F28.7); (b) add the three fields per item. **Recommendation: (a)**; revisit if the owner meets the "kon dit niet goed
  schatten" line in real use.

**Owner answers (2026-12-07, via the lead):** Q1 (a) leave the logged entries (recommendation accepted). Q2 (a) not now
(recommendation accepted). Gate G4 passed; F34 stands as ruled.

## Architect at integration

`docs/next-levels.md`: the Batch 9 open item "Next batch: the fixed-meal editor asks the coach …" moves to a Batch 10
section as done, with the owner's Q1-Q2 answers; its pointer `FoodService.kt:155-169` is corrected to F34's facts (a
PATCH recomputes from the entry's own values). After the deploy (counts only, owner's consent): the owner's fixed-meal
items with a null macro (`coach_profile.fixed_meals`), before and 7 days after.

## Acceptance

In Settings › Coach › Vaste maaltijden, on web and app, an item of a fixed meal without protein, carbs or fat says what
is missing and offers "Laat de coach schatten"; a tap fills only the empty values (the known kcal stays the truth), the
line and the total follow, nothing is stored until Opslaan, and the next log of the meal carries the macros. The server
sends the model only the item's name and amount.
