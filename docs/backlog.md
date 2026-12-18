# Backlog

The one ordered list of open work. `docs/next-levels.md` stays the record of what was built and why; this file says
what is still open and in which order. Built 2026-12-14 from every open, deferred, unverified or "later" note in
`next-levels.md` (source column: `NL<line>` = its line on 2026-12-14, or the ADR).

**How to use it**
- Work top-down: tier P0 first. Inside a tier the order is the priority; the lead may pick a lower row when it
  rides along with a batch in the same area.
- IDs (`BL-n`) are never reused. A new item goes into the tier and place it belongs; its number is 1 + the highest on ANY
  branch, read right before its commit: `git fetch -q origin`, then
  `git log --all --diff-merges=first-parent -p --format= -- docs/backlog.md | grep -oE 'BL-[0-9]+' | sort -t- -k2n -u | tail -1`.
  A retro number likewise: `git log --all --diff-merges=first-parent --name-only --format= -- docs/retros | sort -uV | tail -1`.
  Taken on main at the merge: the branch that merges second renumbers, references included (`git grep -n 'BL-<n>'`).
- Done: remove the row in the commit that lands it and name the ID in that commit and in `next-levels.md`.
- Dropped: move the row to "Dropped" at the bottom with the reason.
- Rows are short: the source holds the detail. Old rows (November) were not re-checked against the code; check
  before building.

Areas: `be` backend, `web`, `app`, `both` both clients, `ops` CI/tooling/fixtures/server, `docs`, `design`.

## P0: Beta and launch (ADR 0044)

| ID | Area | What | Source |
|---|---|---|---|
| BL-256 | ops | Owner's server (homelab repo): take over the closed ports, read-only containers and database network in its own compose file; encrypt the updater's nightly `pg_dumpall` or say how long it stays | ADR 0046 Consequences |
| BL-001 | ops | TestFlight: invite testers (e-mail, or the public link, open since 2026-12-15; consider a tester limit on it) | ADR 0044 §9 B0 |
| BL-002 | app | Household phones move from the old `dev.garmincoach.app` install to the TestFlight app; delete the old app | ADR 0044 §9 B0 |
| BL-003 | ops | Owner's server on `BACKEND_TAG=edge`/`FRONTEND_TAG=edge`, CI publishes `:edge` from main; before the first release tag | ADR 0044 §3 |
| BL-004 | ops | Releases: tag `vX.Y.Z`, image tags `:X.Y.Z`/`:X.Y`/`:latest`, `CHANGELOG.md` (starts with the closed ports and the new `compose.yml`, ADR 0046 §1.1), upgrade check from the previous release | ADR 0044 §3 |
| BL-005 | both | `server: {version, api}` in `GET /api/auth/session`; the app's "werk je server bij" screen below `MIN_SERVER_API` | ADR 0044 §4 |
| BL-006 | app | Build number (`CFBundleVersion`) raised per upload without a hand edit | ADR 0044 §3 |
| BL-194 | ops | `opencoach.nl` live: `opencoach-site` public on ghcr, container on the home server (port 30240), Cloudflare tunnel + DNS (TestFlight build 2 with "Probeer de demo" is installable since 2026-12-15); look at it once in Safari on a real iPhone, light and dark; then App Store Connect support and privacy URLs | `site/README.md` "Deploy" |
| BL-188 | ops | Demo server live (owner steps, `deploy/demo/README.md`): `opencoach-stub` public on ghcr, DNS `demo` at mijn.host, stack + `demo.env` + NPM host → 30235 on the home server, first-night check (restart and wipe after 04:30, `docker stats` under the limits), App Store Connect review notes switch to the demo | ADR 0044 §5.1 D9, D14 |
| BL-010 | docs | Self-host docs: HTTPS routes (reverse proxy, Tailscale, LAN only), allowed hosts | ADR 0044 §7 |
| BL-012 | be | B2: push relay on `push.opencoach.nl` (APNs key, rate limits, instance registration) | ADR 0044 §6 |
| BL-013 | both | B2: `ApnsPushSender`, APNS device kind, end-to-end encrypted payload, Notification Service Extension + App Groups | ADR 0044 §6 |
| BL-014 | app | App can hide "Aankomen" against an older server (the web does): fold into the version check | NL570 |

## P1: Bugs and risks people can meet

| ID | Area | What | Source |
|---|---|---|---|
| BL-186 | be | Two whole-line log-absence checks can match the log prefix: `DeviceCalendarEndToEndTest.kt:506` ("10:00"/"09:00" match the timestamp in that minute), `BodyTargetEndToEndTest.kt:226` (short digits over raw output); test-writer, message only as in `test-levels.md` | retro 043 |
| BL-250 | be | Keep less: FIT file gone once decoded, raw Garmin JSON after 90 days (first move the three values still read from `raw`); `CLAUDE.md` and `raw-plus-parsed.md` change with it; after BL-244, so people can make a backup first | ADR 0046 §2.1, §2.2 |
| BL-251 | both | Routes: off for new users, a setting, start and end cut off every stored route; check Garmin's activity JSON for coordinates | ADR 0046 §2.3, §2.4 |
| BL-301 | both | Veiligheid page: one overview line under the intro ("{n} punten vragen actie" / all OK), and the state on the "Veiligheid ›" row in Beheer (one more read on settings, admins only); new words in ADR 0046 §5 | design review BL-249 |
| BL-303 | app | With the login off (404 `AUTH_DISABLED`) the app still shows Beheer's Gebruikers and Veiligheid rows (through the Mealie setup step), and their pages show a load error whose retry never works; the web hides them. Hide them on `AUTH_DISABLED` | review BL-249 |
| BL-302 | both | Veiligheid page: the "zie deploy/README.md, het stuk …" pointers as links to the public README section (web and app; ADR 0046 §5 now says nothing links) | design review BL-249 |
| BL-252 | both | Export your own data and delete your own account, both after the password | ADR 0046 §2.6 |
| BL-253 | both | A period per person for history and for coach chats, default keep everything | ADR 0046 §2.5 |
| BL-254 | both | Second factor at login (TOTP or passkeys, ruling first) and a list of signed-in devices | ADR 0046 §3 |
| BL-017 | be | Core `ManualWorkout`/`ManualWorkoutDraft`/`ManualWeighIn` default `toString` prints title/kg | NL373 |
| BL-018 | be | A `DataAccessException` detail could log a title at ERROR | NL374 |
| BL-019 | be | Check-in endpoint has no body size cap | NL850 |
| BL-020 | be | One shared forbidden-word list for the privacy end-to-end tests and `HubToolsTest.PRIVACY_FORBIDDEN` | NL453 |
| BL-021 | both | GARMIN-basis REST call: app shows PATTERN avoid rows next to `restAvoid`, web only `restAvoid`: rule and align | NL366 |
| BL-022 | both | Onboarding step 2 preview shows the example Gepland row even when a real plan exists today | NL352 |
| BL-023 | both | CONNECTED but never synced (or first sync not active) shows nothing on Vandaag | NL359 |
| BL-024 | both | "+ in je voordeel" key shows when no row has a mark (LEARNING/NO_DATA) | NL695 |
| BL-025 | both | Trainingen card says "2 voorstellen open" when both are week holds | NL699 |
| BL-026 | both | CARDIO shows as an exercise | NL741 |
| BL-027 | be | Non-strength FIT files with workout steps (runs) store category-less steps | NL741 |
| BL-028 | app | Per-user calendar key uses the username: a renamed account starts OFF | NL615 |
| BL-029 | app | Koppelingen "Opnieuw" after a load error does not re-read `/api/admin/setup` (Mealie row "—") | NL655 |
| BL-030 | both | Batteries: the re-read is dropped when a moment write is in flight (rare) | NL295 |
| BL-031 | be | E58: an out-of-order PUT answer that is not applied leaves no done line | NL358 |
| BL-032 | be | Daily chat limit is count-then-insert | NL643 |
| BL-033 | be | Chat `update_profile` patch validated on the turn's snapshot only (concurrent edit) | NL642 |
| BL-034 | be | DNS resolution is outside the 15 s outbound deadline (R25.8) | NL643 |
| BL-035 | be | Proposals keep a fallback refusal when the item already has an unrelated violation (R26.4) | NL644 |
| BL-036 | be | `GarminPersonalApiClient.awaitTurn` sleeps the full difference when the clock goes backwards | NL755 |
| BL-037 | be | `earlierOfType` drops a same-start sibling of the same type | NL833 |
| BL-038 | be | `ActivityEnricher` counts only fetch exceptions as attempts (a save error fails the stream every run) | NL889 |
| BL-039 | be | Concurrent bootstrap on an empty users table can fail once (DuplicateKeyException) | NL714 |
| BL-040 | be | Concurrent first STRETCHING creation race | NL727 |
| BL-041 | web | A tab left open past midnight keeps yesterday as "today" | NL819 |
| BL-042 | web | Keyboard order differs from visual order below 1100 px (CSS `order`) | NL767 |
| BL-043 | web | Vandaag at a 200 px viewport overflows by 52 px | NL589 |
| BL-044 | web | Synchronisatie panel's long key-file path overflows at 390 px | NL711 |
| BL-045 | web | Because-line after a session shows the session, not the WEEK_CAREFUL mover | NL693 |
| BL-046 | app | AX5: words break inside ("binnengekomen", "Trainingscijfers", "Ovengebakken", "Getting better" in a sore spot's answers, every answer on the body page ("Bet/er", "We/g")); Skia does not hyphenate | NL545, NL602, BL-206, BL-233 |
| BL-047 | app | AX5: "›" (`GcButtons.kt:97-107`) and "↗" (`GarminPages.kt:163`) can break from their word | NL586 |
| BL-048 | app | Steppers lack the adjustable trait (VoiceOver) | NL638 |
| BL-049 | app | "Slaap & stress" truncates in the iPhone segmented switcher | NL751 |
| BL-050 | app | iPad day-rail draws a grey block next to "meestal weg" | NL752 |
| BL-051 | app | iOS `stoneBg` and AccentColor shell tint ignore Increase Contrast and large text | NL170 |
| BL-052 | app | iPad 11" portrait tab bar hides Dagboek behind a chevron (needs an iPad layout decision) | NL639 |
| BL-053 | app | Managing own Energie activities in the app (web has it) | NL324 |
| BL-192 | both | The target page's `target.grip.SPARSE` says "Nog te weinig wegingen om van te leren" when there are enough weigh-ins over too short a period; give it the reason Gewicht has (`weightGrip` would need it too) | ADR 0022 F24.10 review |
| BL-207 | both | Vandaag: a planned session whose time has passed still reads as to come; the row does not look at the clock (check the app) | UX audit Vandaag 2026-12-16, "Dropped" |
| BL-208 | web | "De backend is nu niet bereikbaar. Controleer of hij draait" speaks to the person who runs the server, not to a family member | UX audit Vandaag F10 |
| BL-260 | app | Spot page at the largest text size (AX5): today's question stands one letter per line with "vergeleken met gisteren" printed over it, the answers three screens lower; the caption belongs under the question at every size, as on the card (`SpotPage.kt`, `Question`) | design review BL-233, `ui-ux-designer-a43fb72aa928af6a6.md` B1 |
| BL-261 | app | Spot page and body page: "Opnieuw" does not show that it sends and the focus does not move to the stored word (the card does both); on the body page the failed line pushes the next question down | design review BL-233, A1, A2; built with BL-263 |
| BL-262 | web | A new sore spot comes pre-filled: after "Er doet iets pijn" and a muscle, "Spierpijn" and "Licht" are selected and "Opslaan" works, so quick hands store a wrong health entry that changes the advice; start empty as the app does (`BodyMap.tsx:179`) | UX audit T2 plan 1 |
| BL-263 | both | Spot page and body page after an answer: the question goes ("Weg" cannot be corrected there), the web then says "Je meldde hier vandaag niets"; a failed line there does not name the lost answer; "Zelfde" and "Hetzelfde" are one word. Reproduce once, state table first | UX audit T2 plan 3; retro experiments AE2, AG1 (051, 056) measured when it is built |
| BL-227 | web | "Net bijgewerkt" appears about 9 s after a tap on refresh, also when the server's own sync with Garmin failed: the line must say what happened | build BL-206 |
| BL-228 | web | A failed refresh ("Ophalen lukte niet") is forgotten when you go from Vandaag to Verloop and back: the page then shows the old time as if nothing failed | build BL-206 |

## P2: Next cleanup batch

Backend structure and speed (measured 2026-12-16; the tests that guard the numbers are the source):

| ID | Area | What | Source |
|---|---|---|---|
| BL-216 | be | `core`: 19 packages form one cycle (`weight`, `feedback`, `insights` and `dashboard` are out, ADR 0045; `journal` has its ports and stays in only because it uses `BodyPart` of `body`: that one first, once the check-in on sore spots is on main). Ports to their own feature (out of `core/port`), one feature at a time, then split `planner`, the hub, with its own ADR | `core-package-cycles.txt`, `core-port-types.txt` |
| BL-217 | be | `app`: 12 of 14 packages form one cycle; five classes use a `Jdbc*` class directly, one repository outside `persistence`, one controller on a repository port | `AppArchitectureTest`, `app-package-cycles.txt` |
| BL-218 | ops | `ReadEndpointQueriesTest` measures Energie without consent, chat, own products and own workouts without data: seed them | `read-endpoint-queries.txt` |
| BL-270 | ops | The faster reads of BL-215 and BL-271 are only measured on stub data on the Mac: time home, dashboard, status, insights and journal on the owner's server. Too slow there with years of data: let the core store the Body Battery at wake per day, about half of what is left of the growth on insights: 21 of 41 ms (a migration, and once over the old days) | retro 055, BL-271 |
| BL-220 | be | Features share their models and controllers read `*Queries` ports directly; decide per feature that moves (BL-216) whether others get a small record of their own instead | Strata `spi-ports-return-info-classes`, `inbound-adapters-only-call-use-cases` |
| BL-221 | be | Small end of the architecture rules: `SyncScheduler` makes its own system clock as a default (take the bean, then let `ClockRule` refuse it outside `config`) | review of 90da3db8 and 860f371e, retro 049 |
| BL-237 | ops | The nightly publish starts too late: GitHub began it at 11:13 and 04:18 Amsterdam time in the first two nights, the servers update at 04:00. Start it from the home server, or let the servers update later | retro 052 (048 asked for this at a second late night) |

Cleanup batch 1 (2026-12-14, rulings `docs/proposals/cleanup-1-rulings.md`) closed BL-016, BL-054 to BL-062,
BL-064 to BL-068 and BL-182; BL-063 passed its one observation run and moved to P4; its OUT items already had rows
(BL-085, BL-094, BL-095, BL-114) or got new ones (BL-183 to BL-185). The next batch takes rows from P1 and P4.

## P3: Owner checks and decisions

| ID | Area | What | Source |
|---|---|---|---|
| BL-069 | app | Real photo tests on the iPhone with the real model: a plate with a can of cola (NOVA share), a plate (vitamins) | NL66, NL84 |
| BL-290 | app | Real run with the real model: log a lunch of five items through the coach; every item has vitamins and a NOVA group, and how many seconds the answer takes longer (the separate call, at most 20 s) | ADR 0041 V19 |
| BL-070 | app | Real run: a dish and a jar by photo, kalkoenfilet as "4 plakjes", then 1 plakje with remembered grams | NL598 |
| BL-071 | be | Perplexity real-key test with the new pair (`google/gemini-3.5-flash-lite`, `perplexity/glm-5.3-flash`): link, week draft, chat with a tool round, `reasoning_effort` and `prompt_cache_key` accepted, `cached_tokens` > 0 on the second chat turn, empty balance (402?), a photo with a Gemini model in Eten and in a chat turn with a tool round (data URL accepted? a 400 in the log = withdraw ADR 0029 P4) | NL96-99, ADR 0021 R49, ADR 0029 P4 |
| BL-072 | be | Coach cost C14: after 30 days compare the measured month with the estimate (mid January 2027); refresh prices and `USD_TO_EUR` when providers change them (Gemini 2027-01-01 is in) | NL36, NL37 |
| BL-073 | ops | Retro 042 proposals P1, P5, P7, P8 and retro 038 P3 (deny `gh run watch`): owner decides | NL34, NL101 |
| BL-074 | ops | Owner's server: reverse proxy allows >= 5 MB bodies on `/api` (photos) | NL600 |
| BL-075 | ops | Owner's server: `OPENCOACH_IMAGE_PREFIX` set; `backend.env` may move from `GARMINCOACH_*` names (optional) | NL187, NL201 |
| BL-076 | be | Energie E1: does the "Body Battery report: chunks=96" log show a finer curve? If > 6 points a day, run E1b | NL318, NL319 |
| BL-077 | both | After 14 days of feel answers: one-tap buttons under the note? Two "answer in the coach" asks on Vandaag | NL440, NL459 |
| BL-078 | app | Dark Goed day has ~8 lime/volt items above the fold: judge on the phone | NL166 |
| BL-079 | design | Logo: shorten the "1"-like stem? simpler 16 px tab icon? | NL133 |
| BL-080 | app | App search hint at AX5 reads "Zoek e…": a shorter placeholder? | NL588 |
| BL-081 | both | Last-workout card may skip short walks (decide on real data) | NL868 |
| BL-082 | app | "Account beheren" row to web settings (only if wanted) | NL712 |
| BL-083 | be | Real-data checks (counts only, with consent): Mealie fields, one ICS feed, first weight sync, a Gemini draft and consult, fixed-meal null macros, sync_run counts | NL395, NL438, NL609, NL631, NL632 |
| BL-084 | be | Garmin: tune rate limits on the first 429; how far back activity history goes | NL880, NL885 |
| BL-264 | both | Three sore spots cost three taps: one row that answers them all, from three spots on? And the link says "Nog 2 zere plekken". After BL-263 (one tap, several saves), designer pass first | UX audit T2 plan 4, question 1 |
| BL-265 | both | "Er doet iets pijn" into the check-in card, "Vraag je coach" to the list below it? Now it is one to two screens down. Designer pass first | UX audit T2 plan 5, question 2 |
| BL-210 | both | Large text pushes the check-in on Vandaag to the third screen: put it directly under the advice, at large text only? | UX audit Vandaag F8, T2 question 3 |
| BL-266 | web | Retire `/check-in` (nothing links to it) and send the address to Vandaag? The question after which training a spot got worse goes with it on the web | UX audit T2 question 4 |
| BL-085 | app | Device checks: VoiceOver (batteries, BT5 sidebar, AX5 bar order, shell vs Compose order, editor focus, help read twice, pick keeps focus), login intro and password scroll, save-password prompt, Foto button delay, EventKit first run, onboarding functions, weigh-day screens, tab-bar inset | NL115, NL141-143, NL295, NL297, NL348, NL466, NL561, NL593, NL594, NL616, NL713, NL727, NL749, NL73 |

## P4: Should-fixes, test gaps and flaky tests

| ID | Area | What | Source |
|---|---|---|---|
| BL-183 | app | Release builds still read the Kotlin-side launch settings `initialTab`, `initialScroll`, `uiTestToday`, `uiTestMinute` (`AppSettings.kt:66-96`); only a developer can pass them, but gate them like the Swift ones | cleanup 1 review |
| BL-063 | app | Vitamins: `MicrosSnapshotTest` day-none possibly flaky (passed once in cleanup 1; fails again -> test-writer) | NL89 |
| BL-184 | app | Slot headings are a keyboard Tab stop on iPad (Full Keyboard Access); the web makes the heading focusable only at the 404 moment | cleanup 1 item 19 |
| BL-185 | app | `PlannedMealItem.kt` doc still says `skipped` "absent = false (an older server)"; F35.3 always sends it | cleanup 1 |
| BL-187 | app | `Snapshots.kt:328` gate KDoc: a gate holds EVERY request to its path (also the first GET); to hold only a write use `routes["PUT <path>"] = "HANG"` (comment only) | retro 043 P4 |
| BL-190 | be | SourceHygieneTest rule: no `@ConditionalOnProperty(... havingValue ...)` in main code (read the typed flag, secrets.md); `SchedulingConfiguration.kt:10` is the last one, so it moves to a typed flag first; then secrets.md says "enforced by the test" | retro 044 P4, `reviewer-ace2943eeb13755e8.md` SF1 |
| BL-191 | app | Rule what the login screen's server field shows when a typed login's session check ends Unreachable (ADR 0044 D17 is silent); `useServer`/`serverChanged` stay without the busy guard (their screens never show while the login is busy) | `mobile-implementer-a4963745fda8564c4.md` rounds 2, 3 |
| BL-086 | web | Vitest time-outs under load fail a different few tests each run: confirm on the parent commit, then fix | NL173 |
| BL-087 | app | `AuthTest` "a wrong initial password…": MockEngine list race (ConcurrentModificationException) | NL662 |
| BL-088 | app | Three ⌘-chord UI tests pass only one per fresh simulator boot | NL613 |
| BL-089 | web | Possibly flaky: `SpotHelp.test.tsx`, `TodayView.test.tsx`, `insights/components.test.tsx`; classify per verification.md | NL667, NL677, NL728, NL768 |
| BL-090 | app | Possibly flaky: `WeekRouteTest` iPad width; B23 easy/rhr snapshots differ between runs | NL590, NL665 |
| BL-091 | ops | ESLint `no-irregular-whitespace` with all skips off; Kotlin lint against raw U+00A0; remove raw NBSPs (`VerdictHeader.tsx:271`, `lib/food.ts`, `lib/planWords.ts`, old tests) | NL215, NL216, NL326, NL370, NL607 |
| BL-092 | ops | `tools/words.mjs --check` reports drift for ADR 0021 §10 in `PlanDict.kt`; parity tests do not decode `\uXXXX` | NL371, NL372 |
| BL-093 | ops | Stub fixtures' history ends 2026-11-22 while the status date is 2026-12-01 | NL214 |
| BL-094 | be | Coach cost: `forConnection` reads 90 days of rows per GET/PUT (aggregate in SQL when volume grows) | NL38 |
| BL-095 | both | Vitamins: clients keep a copy of the §1 units and references (contract change to remove) | NL87 |
| BL-096 | both | Feed lines: no-break space before " ·" for every feed error | NL446 |
| BL-097 | app | VoiceOver focus on the changed row after a settings save (R33) | NL656 |
| BL-098 | app | Swift `ModelPickerPage` hard-codes bg/surface hex | NL661 |
| BL-099 | app | Chart captions do not follow Dynamic Type | NL251 |
| BL-100 | app | Per-reason secrets words need the user's role in the app session | NL640 |
| BL-101 | both | Fixed-meal Dagen picker adopts the weigh-day grid (D80 R-3) | NL560 |
| BL-102 | be | Spring end-to-end test: `WeightConfiguration` wires the profile direction into `composition.course` | NL262 |
| BL-103 | be | `JdbcChatTurnStore` forced-rollback test; `ProposalValidatorTest` needs an independent oracle | NL641, NL650 |
| BL-104 | be | Level 3/4 assertions: readiness values in `WorkoutEndToEndTest`; I11 headline metric; downsampling only core-tested | NL831, NL832, NL849 |
| BL-105 | both | No UI test with differing goals and a GARMIN source; no cross-client word-parity test for the spot words | NL239, NL726 |
| BL-106 | app | Missing app tests: Forms.kt edges, first-sync poll and key LEAVE, fixed-meal focus after removal, FEEL card UI, `Tab.visible`, ⌘ chords with Energie, dark Primary by outline not luminance | NL163, NL218, NL327, NL328, NL354, NL397, NL465 |
| BL-107 | app | Snapshot gaps: notify/device-on iPad, WeightMini pixel test, caption D12/D14, Flare/Pulse/IC/large text, dark weight charts, steady-fat-up fixture copy | NL114, NL176, NL228, NL229, NL249, NL266 |
| BL-108 | web | Test gaps: one shared Primary selector list, x-domain fallback without weight, large-text goal note, past-date/saved/error shots, null MetricEffect, service worker in a real browser, revert checks of batch 10 | NL160, NL239, NL250, NL405, NL545, NL853, NL854 |
| BL-109 | ops | Fixture and stub gaps: vandaag-large, weight-empty, battery -large and Gisteren, weigh-day seed, PERFORMING verdict and healing states, workout with both mornings NOT_YET, CONNECTED with manual rows, stub S2/S3 at other dates, 28-day LOSS_* stub test, hand-derived web fixtures from backend shape tests, mock backend PUTs and `/api/insights` | NL219, NL265, NL290, NL291, NL356, NL376, NL561, NL753, NL760, NL838, NL851 |
| BL-110 | ops | Overlap detector false positives (dialogs over text, pinned action bar) | NL111 |
| BL-111 | docs | ADR fixes: ADR 0022 F15.4/F15.6 (old summed entry), ADR 0019 §9 rules into the standards, U22 and ADR 0031 §5 notes for the battery tables, `week-coach.md:482` goal text | NL240, NL292, NL408, NL673, NL767 |
| BL-112 | be | Small code nits: trend `toDate` from the slope, fully qualified names in three tests and `CoachActionService`, nullable `NotificationService` (A24.8), vacuous half of `WeightCompositionJsonShapeTest`, `fitness` -> `call` dependency, broad catch and duplicate fake in check-in, `DashboardController.dashboard(requested)` | NL247, NL248, NL263, NL462, NL463, NL696, NL787, NL850 |
| BL-113 | app | Small code nits: `RuledText` to shared components, stale ⌘1-5 comment, Fake repository dedup, Daily note loader folds a same-text reload | NL296, NL327, NL604, NL787 |
| BL-229 | both | Remove the reason texts no screen draws any more (web `WL/call.ts`, `rangeLine`, `v2Reason`, `nl/day.ts`, app `TodayText` reasons, `CallText.reason`, `WeekText.reasonLine`, `StatusText.strip`); the list is in the rulings, U4 "Out of scope" | `docs/proposals/ux-vandaag-1-rulings.md` |
| BL-230 | app | `V3Dict` is at the JVM limit of 255 constructor arguments: one more word does not compile; split it by screen (new words go in `ReasonDict`/`RedesignDict` until then) | build BL-206 |
| BL-231 | both | Check-in queue, small ends: the app's wiring (`onSpotStored`, and that "Meegenomen" waits for a spot added during the visit) has no test of its own; the web has no test that a spot answered "Zelfde", so still open, keeps its mark, kind and day under "Wijzig"; `heldInVisit` is filled while drawing (`TodayScreen.kt`); after a save that timed out but did land, the web may take a read that started before that save (the app does not, `sentAt` in `CheckinSaver.kt`); an answer waiting on Vandaag can be sent after a newer one from the web's `/check-in`, the morning card or the coach card (seconds, on a slow line) | build BL-206, review BL-233, v5 §13.5 |
| BL-234 | app | App snapshots draw the tab bar with 88 pt of room, the phone needs 99 (`TabBarClearance`): pictures at the "real" height show slightly too much | UX check BL-206, retro 051 |
| BL-269 | app | Snapshot cases for the "Er doet iets pijn" sheet after the region picker, and for a spot page just after "Weg" | UX audit T2 |

## P5: Polish (UI nits)

| ID | Area | What | Source |
|---|---|---|---|
| BL-114 | both | Coach cost: "$" unit before the price fields; price/rate line behind the explain disclosure | NL41 |
| BL-115 | design | Vitamins: at >= 2200 px the section in its own column (proposal, not ruled) | NL90 |
| BL-116 | web | Phone date gap: long dates wrap "Bijgewerkt" at 393 px (`.v3-top` gap) | NL108 |
| BL-117 | both | Kleur swatch control differs between web and app | NL157 |
| BL-118 | web | Focus ring hugs text buttons (outline-offset) | NL172 |
| BL-119 | design | V5-2 leftovers: repeated value in card subtitles, empty Gewicht key, Insights chip, heavy `.en-secondary`, gallery `OutlinedIconButton`, coach-off proposal card, composer "Foto" position | NL212-219 |
| BL-120 | app | App Eten tile height; lone date-stepper "<" on Eten | NL212, NL220 |
| BL-121 | web | Holes in the wide domain grid (Presteren column gap) | NL213 |
| BL-122 | web | Charts: `vector-effect` non-scaling stroke at 320-360; redundant `data &&` guard; `composition.ts:30` spacing | NL228, NL249, NL266 |
| BL-123 | app | Dates row under charts keeps a plain space; goal notes fixed 16 dp inset (`GcListNote`); minis 320 dp wide on iPad | NL230, NL238, NL252 |
| BL-124 | both | Drop "en vocht" from the no-water STEADY sentence when `waterPct` is null | NL253 |
| BL-125 | design | Composition foot size and ink | NL268 |
| BL-126 | both | Batteries: `focusNext` module state; no hairline above the old block; empty reserve on iPad; "Verder" below the fold at 16:00 large text | NL291, NL292, NL294 |
| BL-127 | app | Shell tab label 11 px; iPad sidebar label at large text | NL323, NL325 |
| BL-128 | app | Onboarding: key label not flush, iPad preview words, `status.fetch.failed` word | NL354, NL355 |
| BL-129 | both | `chat.empty`/`chat.intro.body` mention parts that can be off; `garmin.fact.revoke` path text | NL361, NL362 |
| BL-130 | both | E46 readout join can start a line with "·"; Vandaag journal door "›" | NL368, NL370 |
| BL-131 | app | Fixed-meal: unit wraps from its number at AX5, error line ink, line insets | NL399-401 |
| BL-132 | web | Fixed-meal: empty `role="status"` lines, error read twice (also `Entries.tsx:479`), "vet 0 g" for 0.4 g | NL402-404 |
| BL-133 | web | Beschrijven pane at 1440; breadcrumb "Eten ·" wraps at 320 | NL456, NL461 |
| BL-134 | app | AX5 mark that starts a line sits ~5 pt in | NL587 |
| BL-135 | app | Settings forms: bar titles truncate, "Verloopdatum" breaks, `setup.notDone` word, iPad popovers | NL653-657 |
| BL-136 | app | Week planner: native date picker, Toevoegen as confirmation action, inline spinner, feed stacking < 400 pt, repeated "coach staat uit" | NL638 |
| BL-137 | web | Model picker: INVALID_FORMAT reading, disabled chevron, no spinner, `presetOf` formatting | NL658-661 |
| BL-138 | web | Week: unused `week.collapse`, 3440 dock, viewport breakpoint in W8 | NL645 |
| BL-139 | both | Verloop: "In Verloop" subtitle, row spoken order, fitness-age change12w rule, iPad Herstel extra row | NL694-696 |
| BL-140 | app | Presteren door placement; Dagboek double segmented controls | NL699, NL753 |
| BL-141 | web | Login: inline confirm for "Overal uitloggen", close the password form after success, focus after a failed login | NL708, NL709 |
| BL-142 | both | Pain-aware coach: spot page width at 3440, spot Opslaan, "Voor je lichaam" note | NL725, NL726 |
| BL-143 | both | Strength: "since <date>" note, top-weight Y label, "Aangepast" vs "Gedaan", sheet scrim alpha | NL739, NL740 |
| BL-144 | both | Readiness slot bar from `/api/dashboard`; Presteren 3 m/1 j show 28 days | NL751, NL759 |
| BL-145 | web | Level 3/4: type filter in the URL, loading size, error rule, 3440 margins, duration formats, global disabled opacity, `/insights` 1440 layout, `TrendSquares`, sidebar sync line | NL765, NL766, NL836, NL837, NL852 |
| BL-146 | design | Older design leftovers: Day height at 390, What works phone budget, moment title at 360, stacked-bar direct labels, body-map key with nothing marked, zone 1 copy | NL780, NL791, NL816, NL861 |
| BL-147 | be | Catalogue body-part labels ("Rechter bovenste kuit") | NL756 |
| BL-148 | web | Deep link `?date=` before the server's today is known | NL826 |
| BL-149 | design | V5-3: pressed-state shot, tritanopia lime/cyan and zone 4-5 check | NL158, NL167 |
| BL-193 | app | Coach tab: with a longer chat the proposal card is cut flat by the composer at first open (seen in a 393 × 852 snapshot); check on the phone whether the chat opens at its end | design review of `site/`, 2026-12-15 |
| BL-267 | web | New-spot map (`/body?from=today`): opens on the back (the app shows both sides); the list for who cannot aim is one grey line at the bottom; a mild stiff spot has stripes while the legend calls stripes "matig"; no "Er doet iets pijn" and no way back to Vandaag | UX audit T2 F10 |
| BL-268 | both | Sore spots, small ends: web spot page, the question lost its style (`.v3-q`, removed in eb54463b); web without a Garmin, the arrow of "Check-in aanpassen" sticks out of its card (`.v4-check-edit`); "Tik een ander om het te wijzigen" stands there before there is an answer; a failed save gives no cause (no connection) | UX audit T2, severity 1 |
| BL-211 | web | Vandaag: "Training, herstel en slaap" opens its numbers below the screen; the reason in the hero is now a door to the same numbers (BL-206), so decide whether this row can go | UX audit Vandaag F9 |
| BL-232 | both | The why card of web and app differs in the evening, after a session and without last night's sleep (which sentence it keeps): rule it once | build BL-206 |
| BL-238 | web | 18 test files wait for a heading that the loading state can draw too (`ready = () => screen.findByRole("heading"`): two such tests gave three red runs. Run them once with every answer 50 ms late and repair what fails | retro 053, AF2 |
| BL-239 | app | Gewicht at large text: at the largest normal size "Streefgewi/cht" and "aanko/men" break inside the word and the week label wraps as "6 / dec"; at AX5 the "›" of the goal rows stands loose (near BL-047); at AX5 on 320 pt no test looks at the words of an open day, where "Opgeslagen," fits by about 3 pt | design and code review issue 11 |
| BL-240 | web | At 200 % text the sidebar cuts "OpenCoach" and "Instellingen" | design review issue 11 |
| BL-241 | app | Controls built on `gcClickable` show no keyboard focus (iPad with a keyboard); only "Gegeten en verbrand" draws its own ring | design review issue 11 |
| BL-242 | both | "Gegeten en verbrand", small ends: web, a history read that hangs blocks the later ones of that visit; app, no test that another login starts with an empty week; server, `TargetService.history()` is used by tests only; app, at large text the left edge of the keyboard ring of "Ik heb alles ingevuld" may be cut while the day opens (seen in the code, check once on an iPad with a keyboard); both, with real VoiceOver: opening such a day may not announce its reason, a save must | reviews issue 11 |
| BL-299 | web | `next dev` (since 16.5) writes a block into `frontend/AGENTS.md` that tells agents to follow its upgrade reminders. Nobody asked for that: remove it from every diff, and set `experimental.agentUpgrade: false` in `next.config.ts` | build ADR 0022 F38 |
| BL-300 | app | Text buttons (`Verb`, about 50 places) are ink in the app and `accent-text` on the web; v5 §2.7 says `accent-text`. One decision for the whole app | design review issue 11 |
| BL-280 | both | Why a day is "niet volledig", and "Ik heb alles ingevuld", for a person without a Garmin (they do not see "Gegeten en verbrand"); fits the day page of Eten, with BL-236 | ADR 0022 F38.9 |
| BL-292 | be | The first learned expenditure can jump: without a stored one of the last 14 days it starts unsmoothed, up to 25 % from Garmin's average, so the 14th complete day (also by one tap on "Ik heb alles ingevuld") can move the day target at once; start it from Garmin's average instead | review ADR 0022 F38 |
| BL-212 | both | Vandaag, small words: "0,9 SD", "Gereedheid 57" without "van 100", "+1 plek", "Doe maar"; web: one line of text during a long load | UX audit Vandaag, severity 1 |

## P6: Later ideas (need shaping first)

| ID | Area | What | Source |
|---|---|---|---|
| BL-255 | be | Seal coach chats, free text and route points in the database with the server's key; after BL-244, BL-250 and BL-251, check first whether it is still worth it | ADR 0046 §4 |
| BL-197 | both | Coach cost: say a known price rise beforehand (`gemini-3.8-flash` and `gemini-3.6-flash` double on 2027-01-01; the table has the row, the cost line shows only today's price) | beta feedback 2026-12-15 |
| BL-198 | be | Coach cost: the chat and note context carries the whole recipe list (up to 150) while `search_recipes` exists; measure, then send fewer | beta feedback 2026-12-15 |
| BL-201 | both | The estimate of a fixed meal (Instellingen) names the product and offers the others, as the confirm step does | ADR 0029 P6 |
| BL-202 | both | Say it when the Open Food Facts lookup of an estimate failed or was rate limited: now that looks the same as "no product found" | code review issue 9 |
| BL-203 | both | Product choice, small ends: only the prompt protects kcal the person typed; `otherBrands` is not cached; after changing the portion kind and back the app keeps the old size and the web takes the product's; the focus after a choice is not checked with real VoiceOver | reviews issue 9, retro 048 |
| BL-204 | both | A saved meal also in Mealie as a recipe, by a button of its own ("Zet ook in Mealie"); never by itself | ADR 0022 F36.1, owner 2026-12-16 |
| BL-205 | both | Saved meals, later: the coach chat logs one by name; share one with another user of the server | ADR 0022 F36 |
| BL-222 | web | An estimate that lands while Mijn maaltijden is open is lost when, on a wide screen, a planned meal without calories is then added through Snel: open Snel as the existing detour | review issue 10, retro 050 |
| BL-223 | app | iPad, three older faults on Eten: turning the screen with the keyboard open leaves the lower half blank until a field is tapped again; once the "+" sheet was used, turning puts the docked panel back at its start (`sheetClosed` leaves the panel's session closed); with Eten on another day, "+" opened and closed from Vandaag leaves the docked panel adding to today | simulator walk and review issue 10 |
| BL-224 | app | `Snapshots` writes an AX5 picture also in parts of one screen high: at 13,000 px nobody can read it whole, and both design faults of issue 10 were there | retro 050 |
| BL-225 | app | Eten while the next day still loads (slow connection): "Gegeten" on a row of the old day, still on screen, is posted to the new date | review issue 10, older fault |
| BL-226 | app | The add flow's root, small ends: it shows "verwijderd" of another day than it adds to; with the "+" sheet open the docked panel behind it can spend a focus ask; a re-read that empties the list clears a newer "toegevoegd" line | review issue 10 |
| BL-236 | both | "Gegeten en verbrand": from a day that is "niet volledig" or has "niets opgeschreven" to that day's Eten page | design issue 11 (D98) |
| BL-150 | both | NOVA v2: week view, coach naming it, NOVA on search results | NL76 |
| BL-151 | both | Vitamins v2: Mealie recipes and own products, weekly view, the coach reading micros | NL91 |
| BL-291 | both | Fill in the vitamins and NOVA group of food that is already logged as an estimate without them (a button on the day, or once for the last weeks) | ADR 0041 V19 |
| BL-152 | both | Energie: week report (PDF/print), family view, share link | NL322 |
| BL-153 | app | Energie: wheel time picker | NL325 |
| BL-154 | both | Weight: day-level hint for short-term jumps; fat and muscle lines in the chart | NL269, NL271 |
| BL-155 | be | Drop `fatLine`/`muscleLine` from `GET /api/weight` at the next change of that body | NL227 |
| BL-156 | design | Batteries: short statements, a moment that names the part it charges | NL290 |
| BL-157 | both | Week planner rework (own shaping round). Found 2026-12-17: drafts are made but no plan was ever accepted, and `AdjustService.run` stops without an accepted plan, so no adjust card (T1-T4) was ever made. Direction to shape (owner, 2026-12-17: some people want a push, others have a clear goal and need no written plan): ask "Kun je hulp of een duwtje gebruiken bij het plannen van je week?" in the setup, and once to who never chose; Weekplan stays off until a yes. On = the coach brings it: the week as a message on Sunday, today's workout in the daily note, one question after a missed one; each push has its own switch in Meldingen. Later, if missed: adjust fixed sessions without an accepted plan | NL442 |
| BL-158 | both | Dismissed FEEL card per-kind text (ADR 0025 word change) | NL449 |
| BL-159 | both | Push v1.1: food-not-logged opt-in, strength PR highlight | NL564 |
| BL-160 | be | The coach reads the feel; faster activity poll for T1 | NL546, NL547 |
| BL-161 | be | Onboarding: `backfill.active` on `/api/home`; web Garmin key card in Koppelingen | NL363 |
| BL-162 | be | Pain-aware coach: equipment notes, threshold calibration, push/pull and left/right balance | NL720-724 |
| BL-163 | both | Exercise library browser; strength undo UI; iPad two-column exercise page | NL724, NL739, NL742 |
| BL-164 | be | Strength: recovery-aware hold/deload, plateau and planned-heavier advice | NL738 |
| BL-165 | app | Watch app (Connect IQ) | NL608 |
| BL-166 | be | Quality waves 2 (structure) and 3 (tests) | NL608 |
| BL-281 | both | Frameworks to their next minor, one at a time: Spring Boot 4.2 (`JsonAssert` deprecated in 10 test places; does it bring Tomcat ≥ 11.0.29, then drop our constraint), Kotlin 2.5 with Compose 1.13 (new warning on unused return values, in main and test code; app snapshots). Dependabot ignores these minors | Dependabot 19, 20 (2026-12-17) |
| BL-282 | web | Majors of the web's tools: TypeScript 7, ESLint 10, jest-dom 8. Dependabot ignores majors there | Dependabot 15, 17, 18 (closed 2026-12-17, owner) |
| BL-167 | ops | A mobile CI job (a Mac runner costs money; since ADR 0017 D3 `tools/verify.sh` is the app's only gate) | NL324, NL610 |
| BL-168 | ops | Stub compose auth switch; `screenshot.mjs` login/scenario support and overflow culprit; heavy-job lock only if overlaps recur | NL288, NL700, NL716, NL855 |
| BL-169 | app | Custom cairn SF Symbol; iPad Compose hover; Cijfers range control; key remove/replace in the app | NL748, NL750, NL752, NL762 |
| BL-170 | both | Scrub on sleep/load cards; v3 ledes for Trainingen, Wat werkt, Dagboek | NL750, NL758 |
| BL-171 | web | Level 10 ideas: effect-strip dots, filter chips, "Toon als tabel", HR zone shading, metingen settings, icon rail, grayscale sheet | NL762-766 |
| BL-172 | be | Time-of-day comparison (ADR 0005 phase 2) after >= 7 past days | NL792, NL822 |
| BL-173 | be | Level 2-5 ideas: Body Battery descriptor list, exception messages in logs (watch), tie-break note, 13 dashboard computations per detail, youVsGarmin batching, agreement statistics, INSUFFICIENT_DATA reason, patterns by activity name | NL808-814, NL835, NL848, NL857, NL866, NL868 |
| BL-174 | both | Mobility suggestions (roadmap Later 1) | NL869 |
| BL-175 | docs | Designer's proposed standard and anti-pattern entries; inspiration ideas | NL778, NL840, NL867 |
| BL-176 | be | Fitness-age history backfill (unverified API assumption) | NL693 |
| BL-177 | be | `activities()` loads all sessions per request (fine at ~30) | NL740 |
| BL-178 | design | One brand accent for the chart series | NL252 |
| BL-179 | docs | Elevator-pitch video (parked by the owner) | NL619 |
| BL-180 | docs | Photo provenance of the bundled exercise photos (upstream unstated) | NL723 |
| BL-181 | be | `failStaleRuns` skipped in a tiny start window; renamed property only in the README | NL891, NL894 |
| BL-189 | both | Demo extras, if testing asks: rich seeds (journal, body log, coach history), a demo banner after login, hiding refused entries; the shared fixed caps and coach-off via the profile stay accepted until the nightly reset | ADR 0044 §5.1 D13 |

## Dropped

| ID | Why |
|---|---|
| BL-215, part | One connection per read request: measured 2026-12-17 at 2 to 5 ms a request, too little for a change to the separation of users (ADR 0019). A repeated read costs about 0.3 ms. The time was in two sample reads, and those are fixed (`next-levels.md`) |
| — | "Install on both household iPhones" (NL33, NL65, NL82, NL100, NL220): replaced by TestFlight (BL-002) |
| — | `tools/fixture-server.mjs` and `tools/words.mjs` (NL648, NL649): both exist |
| — | Native app cannot receive pushes (NL543): now BL-012/BL-013 |
| — | B8 own products per 100 g (NL563): built in backlog batch 4 |
| — | Mobile full build heap (NL406) and backend CI compiler OOM (NL617): handled by the verification rules |
| — | `logs/*.orig` in another session's scratchpad (NL669): not in this repo |
