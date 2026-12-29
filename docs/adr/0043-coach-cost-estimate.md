# ADR 0043: What the coach costs per month (measured usage, a price table, an estimate)

Status: proposed (architect, 2026-12-13)

## Context
The owner (2026-12-13): "Ik wil bij de koppeling van een ai model ook een gemiddelde kosten aantal zien voor het
gebruiken van de coach." Answers: (1) measured + estimate: every model call records the token counts the provider
reports; after linking, Taalmodel shows the measured average "≈ € x per maand" (last 30 days, scaled to a month); before
linking or with too little use, an estimate from typical use; (2) a built-in price table (input/output per million
tokens, with a "prices as of" date), a user price per connection (web AND app, ADR 0021 R32), a local model costs 0, an
unknown model without a user price shows a text, no amount; (3) per month only, in euro, marked as an estimate.
Owner answers on the draft (2026-12-13): (a) the user price stays in USD per million tokens; (b) the table also carries
the current OpenAI and Anthropic Claude models, from their official pages, with OpenRouter `vendor/` ids; (c) the
measured average shows from the FIRST recorded call (no 7-day wait), over the days measured so far, and the UI says over
how many days; the typical-use estimate stays for the link form and for a linked connection without any recorded call.

What exists (read 2026-12-13; `core/` = `backend/core/src/main/kotlin/dev/opencoach/core/`, `app/` =
`backend/app/src/main/kotlin/dev/opencoach/app/`):
- Port: `ModelPurpose { DRAFT_WEEK, REPAIR_WEEK, ADJUST, CHAT, ESTIMATE_FOOD, DAILY_NOTE }` (`core/coach/port/LanguageModel.kt:9`);
  `data class ModelReply(val text, val toolCalls, val stop)` (`:63`). Every one of its ~120 constructor calls (2 in app main,
  the rest in tests and `core/src/testFixtures/.../FakeLanguageModel.kt`) passes three positional arguments
  (`grep -rn "ModelReply(" backend --include='*.kt'`; `grep "ModelReply(text\s*="` = 0). Core main never builds one.
- The adapter parses `choices[0]` and `finish_reason` only; `usage` is ignored (`app/coach/model/OpenAiCompatibleLanguageModel.kt:130-148`,
  `ModelReply(text, calls, stop)` `:147`). One adapter per model name (`CoachConnectionService.kt:123`).
- `ResilientLanguageModel` returns the reply of whichever attempt answered, unchanged (`ResilientLanguageModel.kt:53-77`,
  `answered` `:85-88`); a failed attempt throws and leaves no reply.
- `CoachConnectionService.forUser` builds the user's model inside `UserScope.run` (`CoachConnectionService.kt:110-117`); the
  owner's ENV model only when `managedByEnv` (`:90`, `:111`, `fromEnvironment` `:129-138`, `FAKE -> FakeLanguageModel()` `:130`).
  `CoachConnectionView` `:52-64`; `UNLINKED` `:287`; PUT order 503 → 400 → 409 → check (`:158-186`, ENV 409 at `:172`);
  absent `fallbackModel` keeps the stored one (`:168`; controller `CoachController.kt:38-60`, `keepFallback` `:83-87`).
  `MAX_MODEL_LENGTH = 200` (`:276`).
- Config `garmincoach.coach.*` (`app/config/CoachProperties.kt:13-31`); the stub stack runs `OPENCOACH_COACH_PROVIDER: fake`
  (`docker-compose.yml:107`).
- Per-user table pattern: `user_id` first in the key, cascade, `user_isolation` RLS, grants (`V53__energy_batteries.sql:10-45`,
  `V17__coach.sql:31-47`); test list `COACH_TABLES` (`backend/app/src/test/kotlin/dev/opencoach/app/support/DataTables.kt:24`).
  `UserScope` is thread-bound; outside a scope every insert fails (`app/persistence/UserScope.kt:10-16`). Latest migration `V57__nova_group.sql`.
- `UrlPolicy.modelBase` accepts http and https bases, no DNS (`app/integrations/UrlPolicy.kt:38-46`). Web presets: Ollama =
  `http://localhost:11434/v1/` (`frontend/components/settings/ModelGroup.tsx:33`).
- Words: the Taalmodel group is ADR 0021 §10 (`docs/adr/0021-week-planner-coach.md:339`, `model.*` `:570-604`), read by
  `frontend/tests/weekWordsParity.test.tsx` and `mobile/shared/src/jvmTest/kotlin/dev/opencoach/mobile/PlanWordsParityTest.kt`
  (`mobile/shared/build.gradle.kts:70-71`); generator `tools/words.mjs`.
- Prompt sizes (source bytes, an upper bound of what is sent): `ChatPrompts` 29.7 KB (`core/planner/CoachChatService.kt:341-664`),
  tool description strings ≈ 20 KB (`core/planner/ChatTools.kt`, `HubTools.kt`, resent on every call), chat history 20 messages
  (`CoachChatService.kt:313`), at most 6 tool rounds (`:310`); `DailyNotePrompts` 4.7 KB (`core/planner/DailyNoteService.kt:204-`),
  three parts of day (`CoachChatService.kt:323-`); `EstimatePrompts` 15.2 KB (`core/food/FoodEstimateService.kt:410-`);
  `PlannerPrompts.kt` 14.5 KB; Sunday draft `CoachScheduler.kt:33`; `dailyChatLimit = 40` (`CoachProperties.kt:27`).
- Prices (all fetched 2026-12-13): Google `https://aistudio.google.com/docs/pricing` (output includes thinking tokens);
  OpenAI `https://developers.openai.com/api/docs/pricing` (redirect target of `platform.openai.com/docs/pricing`; Standard
  tier, ≤ 272K input; no o-series listed); Anthropic `https://platform.claude.com/docs/en/about-claude/pricing` (redirect
  target of `docs.claude.com/...`) and the API ids from `https://platform.claude.com/docs/en/about-claude/models/overview`
  (dateless ids from the 4.6 generation on; Claude 4.7+ tokenizer ≈ 30 % more tokens for the same text); OpenRouter ids
  `https://openrouter.ai/anthropic` (dotted, e.g. `anthropic/claude-sonnet-4.6`; `-fast` variants are separate ids).
  EUR/USD: ECB reference rate 1.0820 USD per EUR on 2026-12-11.
- Zone: `garmincoach.sync.zone` (`app/config/OpenCoachProperties.kt:38`).

## Decision

### 1. Where usage is captured (ruling C1)
- Core port gains a counts-only value and a defaulted field (backward compatible; all existing calls stay valid):
  ```kotlin
  /** ADR 0043: what the provider reported for ONE answered call. [model] = the model that answered. Counts only, never text. */
  data class ModelUsage(val model: String, val inputTokens: Long?, val outputTokens: Long?, val cachedTokens: Long? = null)
  data class ModelReply(val text: String?, val toolCalls: List<ToolCall>, val stop: ModelStop, val usage: ModelUsage? = null)
  ```
  Core never reads `usage`. Why the port and not an adapter callback: the ONE recording point is an app decorator around
  whatever `forUser` returns (resilient OR fake), and the backup attempt is attributed by the adapter that answered
  (`usage.model`), which `ResilientLanguageModel` passes through untouched (`:85-88`).
- App `MeteredLanguageModel(inner, userId, recorder, clock)` (new, `app/coach/model/`): delegates `status`,
  `acceptsImages`, `complete`; after a reply it records `(userId, clock.instant(), request.purpose, usage)`; a reply with
  `usage == null` is not recorded. `forUser` wraps every model except `NotConfiguredLanguageModel`, for the ENV and the
  UI path (`:111`, `:116`). The ENV model is only ever the owner's (`:90`), so its usage counts for the owner only.
- `OpenAiCompatibleLanguageModel.parse` ALWAYS sets `usage = ModelUsage(<its model name>, …)` (the name it sent, not the
  reply's `model` field). Counts: `input = usage.prompt_tokens`; `output = max(completion_tokens, total_tokens - prompt_tokens)`
  (covers servers that report reasoning tokens outside `completion_tokens`; both are billed as output); `cached =
  usage.prompt_tokens_details.cached_tokens`. A missing, non-integer or negative value → that count null; no `usage`
  object → both null (the call still counts, §4). A reply the adapter rejects as malformed is never recorded.
- Failed attempts (429, 5xx, timeout, malformed) are not recorded: the provider gives no counts for them (ruling C2).
- `FakeLanguageModel` (app) sets `usage = ModelUsage("fake", in, out)` with `in = (system + every message text + tool specs
  JSON).length / 4`, `out = (reply text + tool call arguments).length / 4`. The core testFixtures fake stays unchanged.

### 2. Recording (`JdbcModelUsageRepository`, new, `app/persistence/`)
- The write runs in `UserScope.run(userId)` (calls also happen on scheduler threads) and in its OWN transaction
  (`REQUIRES_NEW`): a rolled-back caller never loses a billed call, and a failed write never fails the coach call (caught,
  one WARN line `Model usage not recorded` with the exception class only). No text, prompt, key or body anywhere.
- Retention 90 days: the same transaction deletes the user's rows with `recorded_at < now - 90 days`.
- Unlink keeps the rows (they are what was spent); account deletion cascades.

### 3. Schema: `V59__coach_model_usage.sql` (built as V58; renumbered at the merge, V58 is `food_meal_skip` on main)
```sql
CREATE TABLE coach_model_usage (
    user_id       bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    id            bigint      GENERATED BY DEFAULT AS IDENTITY,
    recorded_at   timestamptz NOT NULL,
    purpose       text        NOT NULL CONSTRAINT coach_model_usage_purpose_check CHECK (purpose IN
                      ('DRAFT_WEEK', 'REPAIR_WEEK', 'ADJUST', 'CHAT', 'ESTIMATE_FOOD', 'DAILY_NOTE')),
    model         text        NOT NULL CONSTRAINT coach_model_usage_model_length CHECK (char_length(model) BETWEEN 1 AND 200),
    input_tokens  bigint      CHECK (input_tokens >= 0),
    output_tokens bigint      CHECK (output_tokens >= 0),
    cached_tokens bigint      CHECK (cached_tokens >= 0),
    PRIMARY KEY (user_id, id)
);
CREATE INDEX coach_model_usage_time_idx ON coach_model_usage (user_id, recorded_at);
ALTER TABLE coach_model_usage ENABLE ROW LEVEL SECURITY;
CREATE POLICY user_isolation ON coach_model_usage
    USING (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint)
    WITH CHECK (user_id = NULLIF(current_setting('garmincoach.user_id', true), '')::bigint);
ALTER TABLE coach_connection
    ADD COLUMN input_usd_per_million  numeric(9,4),
    ADD COLUMN output_usd_per_million numeric(9,4),
    ADD CONSTRAINT coach_connection_price_range CHECK (input_usd_per_million BETWEEN 0 AND 1000 AND output_usd_per_million BETWEEN 0 AND 1000),
    ADD CONSTRAINT coach_connection_price_pair CHECK ((input_usd_per_million IS NULL) = (output_usd_per_million IS NULL));
GRANT SELECT, INSERT, UPDATE, DELETE ON coach_model_usage, coach_connection TO garmincoach_app;
```
A new `ModelPurpose` needs a migration that widens the CHECK (comment in the file, as V53). `coach_model_usage` joins
`COACH_TABLES` (`DataTables.kt:24`).

### 4. Prices and the amount (`app/coach/cost/`, new: `ModelPrices`, `TypicalUsage`, `CoachCostService`)
- **Table** (`ModelPrices`, `key input/output` in USD per million tokens, standard tier, base prompt rates;
  `PRICES_AS_OF = 2026-12-13`; each row carries its provider's source URL from Context in a comment; a row may carry a
  `from` date, the row valid on `clock`'s date wins):
  - **Google**: `gemini-3.8-flash` 0.75/3.75 and `gemini-3.6-flash` 0.75/3.75 (both from 2027-01-01: 1.50/7.50);
    `gemini-3.5-flash-lite` 0.30/2.50 (owner's main); `gemini-3.1-flash-lite` 0.25/1.50 (owner's backup); `gemini-3-flash`
    0.50/3.00 (page id `-preview`); `gemini-3.1-pro` 2.00/12.00 (`-preview`, ≤ 200k); `gemini-2.5-flash-lite` 0.10/0.40;
    `gemini-4-hydrogen` 1.50/7.50. Not on the page, so not in the table: `gemini-2.5-flash`, `-2.5-pro`, `2.0`.
  - **OpenAI**: `gpt-6.3-astra` 8/40; `gpt-6.2-astra` 8/40; `gpt-6-astra` 10/50; `gpt-6.2-sol` 2/10; `gpt-6.1-sol` 2/10;
    `gpt-6-sol` 2/10; `gpt-6.1-terra` 1/5; `gpt-6-luna` 0.10/0.50; `gpt-5.6-sol` 5/30; `gpt-5.6-terra` 2/12; `gpt-5.6-luna`
    0.20/1.20; `gpt-5.5` 5/30; `gpt-5.4` 2.50/15; `gpt-5.4-mini` 0.75/4.50; `gpt-5.4-nano` 0.20/1.25; `gpt-5.2` 1.75/14;
    `gpt-5.1` 1.25/10; `gpt-4.1` 2/8; `gpt-4.1-mini` 0.40/1.60; `gpt-4o` 2.50/10; `gpt-4o-mini` 0.15/0.60. Left out:
    `-pro` models, `chat-latest`, codex and search models (not chat-completions coach models).
  - **Anthropic** (Claude API ids): `claude-fable-5-2` 8/40; `claude-fable-5-1` 10/50; `claude-fable-5` 10/50;
    `claude-opus-5-5` 4/20; `claude-opus-5` 5/25; `claude-opus-4-8`, `-4-7`, `-4-6`, `-4-5` 5/25; `claude-sonnet-5-5` 2/10;
    `claude-sonnet-5` 2/10; `claude-sonnet-4-6` 3/15; `claude-haiku-5-5` 0.10/0.50 (prompts ≤ 100k; the coach's are far
    below); `claude-haiku-4-5` 1/5 (dated id `claude-haiku-4-5-20251001` matches by the suffix rule). Left out: Mythos
    (limited access), retired models, fast mode (`-fast` never matches: higher price).
  - **Perplexity-hosted** (C19): `glm-5.3` 1.40/4.40; `glm-5.3-flash` 0.15/0.50. Perplexity's Google, OpenAI and Anthropic ids
    use the rows above. Others: none (unknown → user price). A new row needs its source URL and fetch date in that change (C4).
- **Matching** (C4): normalise the id: trim, lowercase, strip a leading `models/`, strip a leading `~`, strip ONE leading
  `<vendor>/` segment (OpenRouter `google/`, `openai/`, `anthropic/`); then, only for ids starting with `claude-`, replace
  every `.` with `-` (OpenRouter `anthropic/claude-sonnet-4.6` → `claude-sonnet-4-6`; Gemini and GPT ids keep their dots).
  It matches key `k` when it equals `k` or is `k` followed only by `-`-separated parts that are each `preview`, `latest`,
  `exp` or digits (`gemini-3-flash-preview-09-2025` → `gemini-3-flash`; `gpt-4o-mini-2024-07-18` → `gpt-4o-mini`;
  `gemini-2.5-flash-lite` never matches a `gemini-2.5-flash` key, `gpt-5.4-mini` never `gpt-5.4`, `claude-opus-5-fast`
  never `claude-opus-5`). Several keys CAN match (`claude-sonnet-5-5` also matches key `claude-sonnet-5` with suffix
  `5`; B1 hand-back 2026-12-13): the longest matching key wins (C13).
- **Price of a model id `m` for a user** (precedence, C5): (1) the user's price when `m` is the connection's main model
  (ENV: `garmincoach.coach.input-usd-per-million` / `output-usd-per-million`, both or neither); (2) the table; (3) a LOCAL
  base URL → 0; (4) unknown. LOCAL = the base host is `localhost`, an IP literal that is loopback, site-local, link-local
  or unique-local (fc00::/7), `host.docker.internal`, a name without a dot, or ends in `.local`, `.lan`, `.internal` or
  `.home.arpa` (no DNS lookup). A table hit wins over LOCAL so a local proxy in front of Gemini is still priced.
- **Backup model** (C6): rows are priced by their own `model` (the one that answered). A row whose model has no price
  (rule above, without the user price) is priced at the main model's price; if the main model has none, the state is
  UNKNOWN_PRICE.
- **Money**: `USD_TO_EUR = 0.9242` (ECB 2026-12-11: 1 EUR = 1.0820 USD), a constant with its date next to
  `PRICES_AS_OF`; both shown in the UI (`model.cost.prices`). Cost of a row = `input × inPrice + output × outPrice` per
  million; cached tokens at the row's cached price when it has one (C19), else as normal input. `eurPerMonth` HALF_UP to 2 decimals.
- **Typical use** (`TypicalUsage`, C7; one active person, coach on, per month; tokens ≈ chars / 4 of the sources in Context;
  output includes low-effort thinking):

| purpose | calls | input / call | output / call | derived from |
|---|---|---|---|---|
| CHAT | 150 | 12 000 | 400 | ~2 turns a day × ~2.5 calls (tool rounds); system ≈ 4k + tools ≈ 5k + context and 20 history messages ≈ 3k |
| DAILY_NOTE | 100 | 5 000 | 400 | 3 parts of day + rewrites |
| ESTIMATE_FOOD | 90 | 3 000 | 1 000 | 3 a day; item JSON with micros and nova |
| DRAFT_WEEK + REPAIR_WEEK | 6 | 10 000 | 4 000 | 4.3 Sundays + a repair now and then |
| ADJUST | 8 | 9 000 | 2 000 | ~2 a week |

  Total ≈ 2.70 M input, 0.23 M output a month: `gemini-3.5-flash-lite` ≈ € 1.28, `gemini-3.1-flash-lite` ≈ € 0.94,
  `gemini-2.5-flash-lite` ≈ € 0.33, `gemini-3.8-flash` ≈ € 2.67, `gpt-5.4-mini` ≈ € 2.83, `claude-haiku-5-5` ≈ € 0.36,
  `claude-sonnet-5-5` ≈ € 7.12 (the estimate does not add the Claude 4.7+ tokenizer's ≈ 30 %; measured use does). B1's first step measures the real request sizes on the
  stub scenario (chars/4 of system + messages + tool specs per purpose, through the app fake's counts) and reports them;
  the lead amends this table when a value is off by more than half (C7).
- **Measured vs estimate** (C8, owner answer c): with `zone` = `garmincoach.sync.zone`, `today = LocalDate.now(clock.withZone(zone))`,
  `firstDay` = the local date (in `zone`) of the user's oldest usage row (≤ 90 days, §2). MEASURED as soon as one row
  exists: `days = min(30, ChronoUnit.DAYS.between(firstDay, today) + 1)` (so 1 on the day of the first call, never 0);
  the window is `[start of day (today − days + 1) in zone, now]`; amount = Σ cost of the rows in the window × 30 / `days`.
  A row without counts costs its purpose's typical per-call tokens. ESTIMATE (the typical table × prices of the main
  model) only for a linked connection with NO usage row, or with none of the current main/backup model's rows inside
  the window (all older than 30 days; cleanup 1, 2026-12-14, the code already did this), and for the link form (§5). A LOCAL or zero-priced model is 0
  either way. A first day of heavy setup use scales up honestly ("over 1 day"); the UI always says the day count.

### 5. REST contract (additive; examples in `docs/adr/0043-fixtures/`)
`GET/PUT /api/coach/connection` gain two nullable keys (C9: no separate endpoint, the view is what the summary renders):
- `price: {inputUsdPerMillion, outputUsdPerMillion} | null`: the user's (UI) or ENV price; null = none set.
- `cost: Cost | null`; null only when `provider` is `none` (UNLINKED `:287`).
- `Cost = {basis: "MEASURED"|"ESTIMATE", state: "PRICED"|"LOCAL"|"UNKNOWN_PRICE", eurPerMonth: number|null, days: int|null,
  calls: int|null, priceSource: "USER"|"ENV"|"TABLE"|null, inputUsdPerMillion: number|null, outputUsdPerMillion: number|null,
  pricesAsOf: "2026-12-13", usdToEur: 0.9242}`. `eurPerMonth`: PRICED a number, LOCAL 0, UNKNOWN_PRICE null. `days`/`calls`:
  MEASURED only. `priceSource` and the two prices: the MAIN model's price used; null for LOCAL and UNKNOWN_PRICE.
- **A price change that is known already (#225, 2026-12-26, additive)**: `Cost` gains `nextPrice: {from: "2027-01-01",
  eurPerMonth: 5.34} | null`. Only with `priceSource` TABLE and a row of the main model's table key whose `from` is after
  today: the first such row. `eurPerMonth` is the same amount (same rows and days, or the typical month) with the prices
  valid on that day; equal to today's amount after rounding = null. The key is always there; absent = an older server.
  The clients say it (`model.cost.nextPrice`, right after `model.cost.prices`) only when the later amount is higher.

`connection-measured.json` (linked, 18 days of use):
```json
{"provider": "openai-compatible", "baseUrl": "https://generativelanguage.googleapis.com/v1beta/openai/", "model": "gemini-3.5-flash-lite",
 "fallbackModel": "gemini-3.1-flash-lite", "providerName": "Google Gemini", "apiKeySet": true, "structuredOutput": true, "managedBy": "UI",
 "lastCheck": {"ok": true, "at": "2026-12-13T08:00:00Z", "errorCode": null}, "price": null,
 "cost": {"basis": "MEASURED", "state": "PRICED", "eurPerMonth": 0.87, "days": 18, "calls": 214, "priceSource": "TABLE",
          "inputUsdPerMillion": 0.30, "outputUsdPerMillion": 2.50, "pricesAsOf": "2026-12-13", "usdToEur": 0.9242}}
```
`connection-measured-first-day.json` (linked this morning, 9 calls so far): same connection keys, `"price": null`,
`"cost": {"basis": "MEASURED", "state": "PRICED", "eurPerMonth": 2.41, "days": 1, "calls": 9, "priceSource": "TABLE",
"inputUsdPerMillion": 0.30, "outputUsdPerMillion": 2.50, "pricesAsOf": "2026-12-13", "usdToEur": 0.9242}`.
`connection-estimate.json` (linked, no call recorded yet, user price): same connection keys, `"price": {"inputUsdPerMillion": 0.35,
"outputUsdPerMillion": 2.80}`, `"cost": {"basis": "ESTIMATE", "state": "PRICED", "eurPerMonth": 1.47, "days": null, "calls": null,
"priceSource": "USER", "inputUsdPerMillion": 0.35, "outputUsdPerMillion": 2.80, "pricesAsOf": "2026-12-13", "usdToEur": 0.9242}`.
`connection-unknown-price.json` (`api.perplexity.ai`, `sonar`, no call yet): `"price": null`, `"cost": {"basis": "ESTIMATE", "state":
"UNKNOWN_PRICE", "eurPerMonth": null, "days": null, "calls": null, "priceSource": null, "inputUsdPerMillion": null,
"outputUsdPerMillion": null, "pricesAsOf": "2026-12-13", "usdToEur": 0.9242}`.
`connection-local.json` (`http://localhost:11434/v1/`, `llama3.1:8b`, 10 days of use): `"cost": {"basis": "MEASURED", "state":
"LOCAL", "eurPerMonth": 0, "days": 10, "calls": 96, "priceSource": null, …nulls, "pricesAsOf": "2026-12-13", "usdToEur": 0.9242}`.
`connection-unlinked.json`: today's UNLINKED body + `"price": null, "cost": null`.

`PUT /api/coach/connection` (C10): optional `inputUsdPerMillion`, `outputUsdPerMillion` (JSON numbers). ABSENT (both) =
keep the stored price, EXCEPT when `model` changes: then the stored price is dropped (a price belongs to one model).
Both null = clear. Exactly one set, a value < 0 or > 1000, more than 4 decimals or not a number → 400 `INVALID_FORMAT`,
checked after the name check and before 409 (order: 503 → 400 → 409 → check, `:158-186`). The controller tracks "sent"
like `fallbackModel` (`CoachController.kt:47-59`).

`POST /api/coach/connection/estimate` (new, C11) — the link form's live estimate for the model being picked; pure
computation, no model call, nothing stored, allowed for every user (no 409):
```json
{"baseUrl": "https://generativelanguage.googleapis.com/v1beta/openai/", "model": "gemini-3.1-flash-lite", "inputUsdPerMillion": null, "outputUsdPerMillion": null}
```
→ 200 `{"cost": {"basis": "ESTIMATE", "state": "PRICED", "eurPerMonth": 0.94, "days": null, "calls": null, "priceSource": "TABLE",
"inputUsdPerMillion": 0.25, "outputUsdPerMillion": 1.50, "pricesAsOf": "2026-12-13", "usdToEur": 0.9242}}` (`estimate-request.json`,
`estimate-response.json`). Blank or missing `model` → 200 `{"cost": null}`. An unparsable `baseUrl` is not an error (the
form may be mid-typing): treated as not LOCAL. Price fields as PUT (400 `INVALID_FORMAT`). Always ESTIMATE (measured use
belongs to the saved connection).

### 6. Words (new table here; ADR 0021 §10 unchanged, so `weekWordsParity`/`PlanWordsParityTest` are untouched)
- Words (both clients; NL / EN; verbatim; parity tests parse this table from the line starting `- Words (both clients`;
  the foundation commit runs `node tools/words.mjs docs/adr/0043-coach-cost-estimate.md --section 6 --web frontend/lib/i18n
  --web-file cost --app mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/CostDict.kt` after adding the markers):

| key | NL | EN |
|---|---|---|
| model.cost.title | Kosten | Cost |
| model.cost.amount | ≈ € {amount} per maand | ≈ €{amount} a month |
| model.cost.spoken | Ongeveer {amount} euro per maand | About {amount} euros a month |
| model.cost.belowCent | Minder dan 1 cent per maand | Less than 1 cent a month |
| model.cost.free | € 0 per maand | €0 a month |
| model.cost.local | Gratis: dit model draait op je eigen computer of server. | Free: this model runs on your own computer or server. |
| model.cost.measuredNote | Gemeten over {days} dagen van je gebruik, omgerekend naar een maand. | Measured over {days} days of your use, scaled to a month. |
| model.cost.measuredNoteOne | Gemeten over 1 dag van je gebruik, omgerekend naar een maand. | Measured over 1 day of your use, scaled to a month. |
| model.cost.measuredEarly | Hoe langer je de coach gebruikt, hoe preciezer dit bedrag wordt. | The longer you use the coach, the more precise this amount gets. |
| model.cost.estimateNote | Schatting bij gewoon gebruik: elke dag een paar berichten, je dagnotitie en eten schatten, en elke week een weekplan. | Estimate for typical use: a few messages, your daily note and food estimates every day, and a week plan every week. |
| model.cost.unknown | De prijs van dit model is onbekend, dus er is geen bedrag. | This model's price is unknown, so there is no amount. |
| model.cost.unknownHint | Vul de prijs in bij Koppeling wijzigen. | Enter the price under Change link. |
| model.cost.userPrice | Met de prijs die jij invulde. | Using the price you entered. |
| model.cost.envPrice | Met de prijs uit de serverconfiguratie. | Using the price from the server configuration. |
| model.cost.prices | Prijzen van {date}, 1 dollar = {rate} euro. | Prices as of {date}, 1 dollar = {rate} euros. |
| model.cost.nextPrice | Vanaf {date} wordt dit model duurder: dan ongeveer € {amount} per maand. | This model gets more expensive on {date}: about €{amount} a month from then on. |
| model.price.title | Prijs van het model | Model price |
| model.price.input | Invoer per miljoen tokens | Input per million tokens |
| model.price.output | Uitvoer per miljoen tokens | Output per million tokens |
| model.price.input.spoken | Invoer per miljoen tokens, in dollar | Input per million tokens, in dollars |
| model.price.output.spoken | Uitvoer per miljoen tokens, in dollar | Output per million tokens, in dollars |
| model.price.hint | Leeg laten = de ingebouwde prijs. Staat je model er niet in, neem dan de prijs over van de prijspagina van je aanbieder. | Leave empty to use the built-in price. If your model is not in it, copy the price from your provider's pricing page. |
| model.price.both | Vul beide prijzen in, of laat beide leeg. | Enter both prices, or leave both empty. |
| model.price.invalid | Vul een bedrag in van 0 tot 1000. | Enter an amount from 0 to 1000. |

- Placeholders: `{amount}` two decimals, NL comma, EN dot ("0,87" / "0.87"); `{days}` whole number; `{date}` the client's
  long date of `pricesAsOf` (NL "13 december 2026", EN "13 December 2026"); `{rate}` `usdToEur` with two decimals ("0,92").
  The "€ " in NL is a normal space (no U+00A0, CLAUDE.md).
- Parity: web `frontend/tests/costWordsParity.test.ts`, app `mobile/shared/src/jvmTest/kotlin/dev/opencoach/mobile/CostWordsParityTest.kt`
  (the pattern of `novaWordsParity.test.ts` / `NovaWordsParityTest.kt`: parse from the marker line, FAIL when missing, row count 24).
- `model.price.input` / `.output` are the visible labels (#173, 2026-12-26): the field shows "$" before the number, muted and
  not part of the value. A screen reader hears the `.spoken` word instead, with the unit; it starts with the visible label, so voice control finds the field.

### 7. Clients (web and app the same; layout is the designer's)
- **Summary** (linked, incl. ENV): a row `model.cost.title` after Reservemodel (web `ModelGroup.tsx:293`, app
  `CoachSettings.kt:307`). Value by state: PRICED → `model.cost.amount` (`model.cost.belowCent` when `eurPerMonth` = 0);
  LOCAL → `model.cost.free` + `model.cost.local`; UNKNOWN_PRICE → `model.cost.unknown` (+ `model.cost.unknownHint` when
  `managedBy` is UI). Under it (PRICED and LOCAL): MEASURED → `model.cost.measuredNoteOne` when `days` = 1, else
  `model.cost.measuredNote` with `{days}`, plus `model.cost.measuredEarly` while `days` < 7; ESTIMATE → `model.cost.estimateNote`; PRICED adds `model.cost.userPrice` / `model.cost.envPrice` for `priceSource` USER / ENV, then `model.cost.prices`.
  Accessible name of the amount: `model.cost.spoken` (a screen reader never reads "≈").
- **Form** (Koppeling wijzigen / Taalmodel koppelen; web `ModelGroup.tsx:447`, app `CoachSettings.kt:431-440`,
  state `SettingsForms.kt` `ModelForm` `:286`, body `:505`): after Reservemodel a group `model.price.title` with two decimal
  fields `model.price.input` / `model.price.output` (both "," and "." accepted, max 4 decimals), `model.price.hint` under
  them, prefilled from `price`; placeholder = `cost.inputUsdPerMillion`/`outputUsdPerMillion` when `priceSource` is TABLE.
  Client checks before sending: one empty → `model.price.both`, out of 0..1000 → `model.price.invalid`, both on the price
  row; a server 400 the client did not predict shows the form's generic save error. Switching Soort clears both fields
  (as the backup, R39.2); changing Model keeps what is typed (the PUT then sends it for the new model).
- **Live estimate in the form** (owner: "bij de koppeling"): once Model is non-empty, the form calls
  `POST /api/coach/connection/estimate` with Adres, Model and the price fields (only when both are valid), 400 ms after the
  last change, the newest answer wins; it shows the same lines as the summary (always ESTIMATE) under the price group,
  polite live region (web `aria-live="polite"`, app accessibility live region), no focus move. Any error or `cost: null`:
  the lines are hidden, nothing else changes. The PUT sends `inputUsdPerMillion`/`outputUsdPerMillion` always (null when
  empty) so the form's state is what is stored.
- Not on Vandaag, coach chat or setup steps in v1.

### 8. Stub and tests
- App `FakeLanguageModel` reports usage (§1); `docker-compose.yml` stub backend gains `OPENCOACH_COACH_INPUTUSDPERMILLION: "0.30"`
  and `OPENCOACH_COACH_OUTPUTUSDPERMILLION: "2.50"` (lead), and a new `tools/stub/coach-usage-seed.sql` (lead; same owner
  guard as `tools/stub/coach-seed.sql:20-30`) inserts 14 days of rows so the stub shows a 14-day MEASURED amount
  (without the seed the stub shows MEASURED over 1 day after its first fake call).
- Fixture readers (`grep -rl apiKeySet` over `docs/adr/*-fixtures tools/fixtures mobile frontend/tests backend/*/src/test`,
  2026-12-13): `tools/fixtures/_base/GET_coach_connection.json`, `_base/PUT_coach_connection.json`,
  `food-estimate-unlinked/GET_coach_connection.json`, `not-configured/GET_coach_connection.json` (served by `tools/fixture-server.mjs`);
  `mobile/shared/src/commonTest/fixtures/plan-connection.json` (read by `TodayRedesignTest`, `PlanSnapshotTest`, `Snapshots.kt`
  under `mobile/ui/src/jvmTest/kotlin/dev/opencoach/mobile/ui/`); `frontend/tests/week/fixtures.ts`; tests `CoachConnectionEndToEndTest`, `CoachEnvironmentEndToEndTest`,
  `CoachSecretsKeyTest`, `CrossUserIsolationTest`, `PlanDecodeTest`, `SettingsFormsTest`, `PerplexityPresetTest`,
  `PerplexityFormUiTest`, `SettingsFormsSnapshotTest`. Every copy gains `price` and `cost` (null or a fixture value) in ONE round.

## Out of scope (v1)
Per-purpose breakdown, history graphs, budgets or alerts, per-request fees (Perplexity), long-context
(> 200k) tiers, live exchange rates or price fetching, OpenAI `-pro`/codex/search models, Claude Mythos and fast mode,
a tokenizer factor in the estimate, cost on Vandaag or in the chat.

## Consequences
- Each answered model call writes one small row (no text); the owner sees what the coach really costs and what a model
  would cost before linking. Prices and the rate age: a dated table and constant, changed by a code change only.
- Calls billed but failed (a timeout after the provider worked) are invisible; the amount is a lower bound for those.

## Rulings
- **C1:** usage travels as `ModelReply.usage: ModelUsage? = null` (core port, counts only); one app `MeteredLanguageModel`
  around every configured model records it; core never reads it.
- **C2:** only answered calls are recorded; no `usage` in a reply = both counts null, still recorded; failed attempts never.
- **C3:** `coach_model_usage` per user, RLS, own transaction, 90-day retention, never text; prices on `coach_connection`; V59.
- **C4:** built-in table = the Google, OpenAI and Anthropic rows of §4 (USD, official pages fetched 2026-12-13, URL per
  provider, dated `from` rows); matching = normalise (`models/`, `~`, one `vendor/` prefix stripped; `.` → `-` for
  `claude-` ids) then exact or key + version-only suffix; a new row needs a source URL and date read in that change.
- **C5:** price precedence user/ENV (main model only) → table → LOCAL 0 → unknown.
- **C6:** each row priced by the model that answered; an unpriced backup takes the main model's price.
- **C7:** typical-use table of §4; B1 measures and the lead amends.
- **C8:** MEASURED from the first recorded call: `days = min(30, local days from the first call's date to today + 1)` in
  `garmincoach.sync.zone`, window from the start of that local day, scaled × 30 / `days`; the UI names the day count.
  ESTIMATE only for the link form and a linked connection without any usage row.
- **C9:** `price` and `cost` on the connection view (GET, PUT); `cost` null only when unlinked.
- **C10:** PUT prices: absent keeps (dropped on a model change), both null clears, invalid 400 `INVALID_FORMAT` before 409.
- **C11:** `POST /api/coach/connection/estimate` for the form; no 409, no outbound call; blank model → `cost: null`.
- **C12:** euro only, `USD_TO_EUR = 0.9242` (ECB 2026-12-11), shown in the UI; user prices are entered in dollars.
- **C13 (lead, after B1, 2026-12-13):** several matching keys → the longest key wins (an exact match is the longest).
- **C14 (lead, after B1's C7 measurement, 2026-12-13):** the stub measured CHAT ≈ 9.9k input/call (table 12k: kept) and
  DAILY_NOTE 1.7k, ESTIMATE_FOOD 0.8k, DRAFT_WEEK 1.4k (table 5k, 3k, 10k). The stub's context is nearly empty (no
  months of history, no profile, no plan), so these are lower bounds, not typical use; the table stays as derived from
  the real context sizes. The measured amount (C8) replaces the estimate as soon as a person uses the coach, so the
  estimate only steers the first choice. Re-check: compare the owner's measured month with the estimate after 30 days
  (docs/next-levels.md).
- **C15 (lead, after the B1 review, 2026-12-13; amends C8):** MEASURED counts only rows whose `model` is the connection's
  CURRENT main or backup model (normalised as C4). No such row in the window → ESTIMATE (the old model's use never shows
  as the new model's cost). Unlinking (`provider: none`, DELETE) deletes the user's `coach_model_usage` rows in the same
  transaction; the 90-day cleanup also runs on that path. A linked user who stops using the coach keeps rows ≤ 90 days
  older than their last call: accepted. `days` (C8) counts from the first row of the current main or backup model (lead
  after the fix round). The ENV owner with `provider: fake` and no model: the cost model is `fake` (its rows' model id).
- **C16 (lead, after the B1 review; amends C4):** for `claude-` keys a version-only suffix must be an 8-digit date
  (`claude-haiku-4-5-20251001`); `claude-sonnet-5-6` never matches `claude-sonnet-5` (unknown until the table has it).
- **C18 (lead, after W1, 2026-12-13; web and app the same):** the form's live estimate omits `model.cost.unknownHint` (it
  would point at the form itself); `model.cost.prices` shows for PRICED only (not LOCAL); the price fields' placeholder is
  the TABLE price of the model being picked (else of the saved model while unchanged); an unpredicted 400 on save shows
  the form's generic save error (§7), the client prevents invalid prices first. After the W1 design review:
  `model.cost.prices` loses "De echte kosten kunnen afwijken." ("≈", Gemeten/Schatting already say it); the price group
  title is styled as the Soort title and the live estimate is labelled `model.cost.title` at the hint inset (both clients).
- **C17 (lead, after the B1 review; amends C10):** a PUT with one price key null and the other absent counts as "both null"
  (clears). ENV prices: one of the two set, negative or > 1000 → no ENV price and one WARN at start (no value in the log).
- **C19 (lead, 2026-12-15, with ADR 0021 R49; amends C4 and §4's Money):** a table row may carry a cached-input price. A
  MEASURED row's `cached_tokens` (at most its input) cost that price, the rest of the input the normal price; without a
  cached price (a user or ENV price, a row without one) every input token costs the normal price. Cached prices per
  million (read 2026-12-15): Google `aistudio.google.com/docs/pricing` and `/docs/caching`: `gemini-3.8-flash` and
  `gemini-3.6-flash` 0.075 (from 2027-01-01: 0.15), `gemini-3.5-flash-lite` 0.03, `gemini-3.1-flash-lite` 0.025,
  `gemini-2.5-flash-lite` 0.01; Perplexity `docs.perplexity.ai/docs/orchestrator/models`: `gemini-4-hydrogen` 0.075,
  `gpt-6-luna` 0.01, `gpt-5.6-luna` 0.02, `gpt-5.4-mini` 0.075, `gpt-5.4-nano` 0.02, `glm-5.3` 0.26, `glm-5.3-flash` 0.03. The
  two `glm` rows are new (that page; `glm-5.3-flash` is free through 2026-12-15, the row is its price after). The ESTIMATE
  assumes no cache (an upper bound). No contract change: `cost` keeps its fields. `PRICES_AS_OF` stays 2026-12-13: the
  OpenAI and Anthropic rows were not read again.

## Verification
- Backend (`./gradlew build test --rerun`; new classes: `ModelPricesTest`, `CoachCostServiceTest`, `MeteredLanguageModelTest`,
  `CoachUsageMigrationTest`): `ModelPricesTest` (matching table incl. `models/`, `~`, `google/`, `openai/`, `anthropic/`,
  `anthropic/claude-sonnet-4.6` → `claude-sonnet-4-6`, `gemini-3.5-flash-lite` keeps its dot, `claude-haiku-4-5-20251001`,
  `gpt-4o-mini-2024-07-18`, preview/date suffixes; never: `-lite` → non-lite, `gpt-5.4-mini` → `gpt-5.4`,
  `claude-opus-5-fast` → `claude-opus-5`; the 2027-01-01 rows by clock); `CoachCostServiceTest` (C5-C8: user > table >
  LOCAL > unknown, a local proxy with a Gemini id priced, backup row priced own / main fallback; zero rows → ESTIMATE, one
  row today → MEASURED `days` 1, first call yesterday 23:30 local → `days` 2, 45 days of rows → `days` 30 and only the
  window counted, a first call whose UTC date differs from its `zone` date, null-count rows at typical tokens, rounding,
  belowCent as 0.00); `OpenAiCompatibleLanguageModelTest`
  (usage parsed, `total − prompt` > completion, absent/negative/string counts → null, malformed → no reply);
  `ResilientLanguageModelTest` (backup reply keeps the backup's `usage.model`); `MeteredLanguageModelTest` (records on
  reply, nothing on exception, a throwing recorder never fails the call); `CoachUsageMigrationTest` (V59: CHECKs reject a
  bad purpose, negative counts, one price without the other, > 1000); `CoachConnectionEndToEndTest` (the six connection fixtures
  strictly, PUT absent/null/one/invalid/model-change, check order, estimate endpoint 200/400/null); `CoachEnvironmentEndToEndTest`
  (ENV price → `priceSource: ENV`, rows under the owner); `CrossUserIsolationTest` + `MultiUserSchemaTest` with the new table
  (user B never sees or prices A's rows); `DataMinimisationEndToEndTest`: the columns of `coach_model_usage` are exactly
  the eight of §3 (no text column) after a chat turn.
- Clients: words parity (§6); strict decode of every `0043-fixtures` file; summary in the four states; form price
  validation, Soort clears, live estimate debounce/newest-wins/quiet on error, the MEASURED note for `days` 1, 6 and 18
  (`measuredEarly` only below 7); snapshots (app) and screenshots (web) of MEASURED (1 day and 18 days), ESTIMATE,
  UNKNOWN_PRICE, LOCAL and the form with a live estimate; the owner's iPhone after M1 (ENV: read-only).

## Tasks (one heavy job at a time; builders run only their test classes, the lead the full verification)
**F0 foundation** (lead): words markers + `tools/words.mjs` run for both clients; compose stub env; `coach-usage-seed.sql`.
**B1 backend** (`backend-implementer`; B1a core port + adapter + fake + metering, B1b schema + prices + cost + contract):
first step C7's measurement, reported. Files: `core/coach/port/LanguageModel.kt`; app `coach/model/{OpenAiCompatibleLanguageModel,
FakeLanguageModel,MeteredLanguageModel}.kt`, `coach/cost/*` (new), `coach/CoachConnectionService.kt`, `web/CoachController.kt`,
`config/CoachProperties.kt`, `persistence/JdbcCoachRepositories.kt` (`JdbcCoachConnectionRepository`), `persistence/JdbcModelUsageRepository.kt` (new),
`V59__coach_model_usage.sql`; tests above; the fixtures of §5 and §8 regenerated in one round. Failure modes to test: a
provider without `usage`, a write failure, a rolled-back caller, ENV owner, unlinked, two users.
**W1 web** (`frontend-implementer`, after B1's review): `lib/api.ts` (`CoachConnection` `:3141`, input `:3157`, the estimate
call), `components/settings/ModelGroup.tsx`, `lib/i18n/{nl,en}/cost.ts`, tests `Model.test.tsx`, `ModelPicker.test.tsx`,
`FallbackModel.test.tsx`, `frontend/tests/week/fixtures.ts`, `costWordsParity.test.ts`, a decode test over `0043-fixtures`.
**M1 app** (`mobile-implementer`, after B1's review; not in parallel with W1's heavy checks): under
`mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/`: `api/PlanDto.kt` (`:306`), `api/OpenCoachApi.kt` (`:385-431`),
`state/SettingsForms.kt` (`ModelForm`), `i18n/CostDict.kt` (new); `mobile/ui/src/commonMain/kotlin/dev/opencoach/mobile/ui/screens/settings/CoachSettings.kt`; tests `SettingsFormsTest`, `ModelFallbackTest`, `ModelPickerTest`, `PlanDecodeTest`, `CostWordsParityTest`,
snapshots.
Acceptance for each: §7 behaviour in the four states (MEASURED from the first call, with its day count), the fixtures decode strictly, parity green, no key/text in any log.
