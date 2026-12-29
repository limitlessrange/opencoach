# Week planner + coach — Shaping Notes

## Scope
The user (2026-11-29) asked for a week planner and help getting a grip on weight, meals and activities: use Mealie
for meal planning, plan workouts, check how the user feels, and read the calendar to see what is possible. GarminCoach
should be a real coach.

Slice 1 (this spec): week plan (workouts in free calendar slots, meals from Mealie), Sunday draft, mid-week adjust
proposals, coach chat with intake, weight trend from Garmin. Web + app. Contract and rules: ADR 0021.
Slice 2: food log (planned meal, Open Food Facts search + barcode, LLM describe-estimate, daily kcal + protein target).
Slice 3: more providers, planned workouts as ICS export, push reminders.

## Decisions (AskUserQuestion answers, 2026-11-29)
- Coach brain: Claude or Gemini would be fine → outside LLM accepted (ADR 0021 §0).
- LLM role: **LLM plans, rules guard** (recommended option chosen).
- Calendar: **ICS feed URL (any)**.
- Mealie: **Coach plans into Mealie**.
- Tracking: weight in Garmin; food was in MyFitnessPal until it became paid, so building a food log would be welcome.
- Food log v1 (slice 2): all four: ate my planned meal, search + barcode, quick add / describe, daily target.
- First slice: **Week plan + coach chat**. Clients: **web + app, no visuals**.
- Follow-up (after the plan): "Im not home. Can you start without? It will be the Gemini api key. It should be easily
  exchangeable. That way we can decide what llm we choose later (local, Gemini or Claude)." → provider-neutral
  `LanguageModel` port in core; first adapter OpenAI-compatible (covers Gemini and local servers); Claude later on the
  official SDK; `fake` for stub/tests. Mealie/ICS/key checks move to the end (ADR 0021 §13).

## Spikes
- Garmin weight + goal endpoints exist in the official spec (`docs/garmin/personal-api-schemas.txt:39,114,119`).
- Mealie v2 docs: API tokens at `/user/profile/api-tokens`; meal plans at `/api/households/mealplans`.
- Not verified (user away): Mealie version / entryType values / nutrition coverage, an ICS feed, weight unit, a real
  model call. All in ADR 0021 §13.

## Context
- **Visuals:** none.
- **References:** see references.md.
- **Product alignment:** mission "learns what works for your body" + "lead with a so-what": the week plan is the
  forward-looking so-what. Reverses roadmap "Deprioritised: outside-LLM AI coach" by explicit user decision.

## Standards applied
See standards.md: kotlin-style, rest-api, time-and-clock, migrations, raw-plus-parsed, adding-an-endpoint, sync-model,
spec-deviations, http-failure-modes, module-boundaries, secrets, api-layer, ui-states, design-anti-patterns,
test-levels, garmin-fixtures, delegation, verification.
