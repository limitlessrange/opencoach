# Proposal 01: UX research (personas, journeys, pains, jobs, success criteria)

Role: UX researcher, redesign phase 3. Written 2026-11-29. Inputs: `00-brief.md` (binding), `01-inventory.md` (cited
as **Inv §n** / **P#** / **F#** / **C#**), `02-research.md` (**Res §n**), `agent-os/product/mission.md`, the Context
sections of ADRs 0021, 0022, 0023, and ADRs 0018/0019 for the user model. **[A]** = an assumption, not evidence.
No analytics exist (C9), so every frequency is inferred (Inv §3). Validate them with the test script in §6.

---

## 1. Personas

### 1.1 Primary: "the creator" (the actual user; invite-only ADMIN of a self-hosted instance)

| | Evidence |
|---|---|
| Plays basketball (high HR, intermittent) and does yoga for recovery; wants to perform better without overdoing it | `mission.md` "Target Users" |
| **Struggles with weight, meals and activities and asks for a coach**: "I have a lot of problems getting grip on my weight, meals and activities. I need help. … Check how im feeling. Integrate my calendar … I really need the garmin coach to be a coach." | ADR 0021 Context; `shape.md:4-7` |
| Lost MyFitnessPal ("became paid"); wants GarminCoach to log food and set an adaptive daily target at 0.5 kg/week | ADR 0022 Context 1-3 |
| Weighs in daily on a Garmin scale; uses Mealie at home for recipes; uses an outside LLM (Gemini first) | ADR 0021 Context 1-5, §7 |
| Keeps calendars on the iPhone, including Apple calendars that only offer public links | ADR 0023 Context |
| Self-hosts (home server, reverse proxy), is the ADMIN, invites others; each user brings their own Garmin key | ADR 0018 §1, ADR 0019 §0 |
| Dutch-speaking; the app defaults to NL with EN available | words tables NL + EN (brief §4) |
| Says how the app is now used has changed: "The goal of this app has drastically changed." | `roadmap.md` "Next after slice 2" |

- **Goal:** know each morning what to do today, eat to a number without effort, and see the weight move.
- **Frustration today:** the app answers "how is my Garmin data" first (P1). Weight, food and plan sit lower down or
  in other tabs (P2, P3, P9).
- **Devices [A]:** iPhone through the day (logging at the table, the barcode on the package). iPad or the web on the
  ultrawide in the evening and on Sunday (plan review, trends). The iPad sidebar, the ⌘ shortcuts and the wide
  layouts (Inv §1.3, Facts 15) suggest this but don't prove it.
- **Risk profile [A]:** a person who "needs help" with food drops logging when it costs effort. The adaptive target
  learns from intake against the weight trend (ADR 0022 Context 2). Every skipped log weakens the coach, so the cost of
  logging is a product risk, not just a UX risk.

### 1.2 Secondary: "the invited athlete" (USER role, own key, set up by the admin)

| | Evidence |
|---|---|
| Logs in with an account the admin created; must change the password on first login | Inv §2.1, ADR 0018/0019 (no sign-up) |
| Brings their own Garmin key, and maybe their own LLM connection and Mealie token | ADR 0019 §0; Inv §2.8 |
| Lands on an empty Garmin verdict with no guidance. "Aan de slag" is only a Settings row, and a missing key has no state outside Settings | P8, F9 |

- **Goal [A]:** the same coach value as the primary user, but with less patience for setup and less knowledge of what
  a "Taalmodel" or an ICS link is.
- **Why the persona matters:** first-run cost is "setup-once" for the creator but decides whether this user stays.
  This persona sets the bar for blocked states and first-run guidance (Res §3.4, §4.13–14).
- **[A]** May not have Mealie or calendars. Planned meals and busy days are then empty, and the empty states must
  explain why without nagging.

### 1.3 A mode, not a person: "the operator" (the creator on maintenance days)

Key rotation, user admin, Mealie server, model connection, sync problems (Inv §3 "Setup-once", "Rare"). Rare, but it
must stay complete and editable in the app (R32, brief §8). **Design implication:** keep it out of the daily surfaces
(P7, P12). Reachable, never prominent.

---

## 2. Journeys: a day and a week (iPhone, current tap cost from Inv §2/§4)

Taps from a cold launch on Vandaag; ↓ = scroll needed. Frequency per Inv §3.

| When | Moment | Freq. | Current path and cost | Friction |
|---|---|---|---|---|
| 07:00 | **Morning check**: how am I, what's today | daily | Launch → verdict (0) → ↓ Fits list → ↓ Gepland (0, ↓) → ↓ Eten row (0, ↓) | Training and food sit below the three Garmin answers (P1) |
| 07:01 | Check-in: energy + spot follow-ups | daily | ↓ energy (1), +1 per spot | Sits between Eten and the proposals, mid-scroll (P1, P5) |
| 07:02 | Decide a coach proposal | ~daily | ↓↓ "Doe maar" (1) | Proposals come after the check-in, at the bottom (Inv §2.2) |
| 07:03 | See today's workout in context | daily | Gepland row (1) → **switches to the Week tab** | Loses the back stack (P9) |
| 07:05 | **Weigh-in glance**: is it going the right way? | daily | Week (1) ↓↓ foot, or Presteren (1) ↓↓ card | Not on Vandaag. Three places (P2, F6) |
| 08:00 | Log breakfast (often 2-3 items) | several/day | Eten row ↓ (1) → Eten toevoegen (2) → method (3) → item → amount → Toevoegen (5-6) → Klaar → back (7) | Two taps before choosing a method (P10). The sheet staying open helps (D56) |
| 12:30 | Log lunch by barcode | several/day | as above, scan in the search field: 5-7 | Barcode sits behind Zoeken (3-4 taps to the camera) |
| 15:00 | Snack: "how much is left?" | several/day | Launch → ↓ Eten row (0, ↓) | Number below the fold |
| 18:30 | Ate the planned dinner (Mealie) | daily | Eten (1) → Toevoegen (2) → Gegeten (3) → Klaar (4) | Four taps for a meal the app already knows |
| 19:00 | Basketball / yoga (watch records, auto-matched) | 3-5×/wk | 0 (auto); manual Gedaan: Week (1) → ⌄ (2) → status (3) | Rare manual case, fine |
| 21:30 | After the workout: how did it go | 3-5×/wk | Trainingen (1) → workout (2) | In-screen swap, no native back or edge swipe (P15) |
| 22:00 | **Evening**: last log, day incomplete?, journal (sauna, alcohol) | daily [A] | Eten: incomplete (2); Dagboek (1) → item (2) | No "day in review"; how-you-feel split across tabs (P5) |
| next 07:00 | Mornings after a session | 3-5×/wk | Trainingen (1) → workout (2) ↓ | Fine once found |
| Sun 18:00+ | **Plan review**: read the draft, accept | weekly | Week (1) ↓ → Neem dit plan (2); from Vandaag door ↓↓ (1) → (2) → (3) | Door is deep on Vandaag; tab jump (P9) |
| Sun | Ask the coach to change something | weekly | Week (1) → Coach › (2) → type; off → opt-in sheet; no model → Settings | Chat has no fixed home (P11) |
| Sun / Mon | **Weekly target check**: target, pace, 8-week trend + weight | weekly | Eten (1) → Je dagdoel (2); weight elsewhere (Week foot) | Target and weight on different screens (F6) |
| episodic | Sore knee: new spot | episodic | Dagboek (1) → Lichaam (2) → … ≈7 | Long, and separate from the check-in (F8) |
| once | First run (invited athlete) | once | Login → password → empty Vandaag → gear (1) → key (2) → Opslaan (3) → Week en coach › Aan de slag … | No guidance (P8) |

**Daily tap budget today [A, from the table]:** morning ≈4 taps plus 3 scrolls, 3 meals × 4-7, 1-2 snacks ×
5-7, evening 2-4. That is roughly **25-40 taps a day**, of which food is 60-70%. Food is where the redesign wins most.

---

## 3. Pain points ranked (severity × frequency)

Severity: 3 = derails the job or erodes the coach's data, 2 = costs time or context, 1 = annoyance or inconsistency.
Frequency: 4 = several a day, 3 = daily, 2 = weekly, 1 = episodic, once or rare.

| # | Pain | S | F | S×F | Evidence |
|---|---|---|---|---|---|
| 1 | Logging food costs 2 taps before choosing a method; barcode 5-7 in total; no add entry on Vandaag or the other tabs | 3 | 4 | **12** | P10, F2; `FoodDay.kt:206`, `FoodAdd.kt:188` |
| 2 | Vandaag's first read is Garmin readiness (three domain answers, test-pinned fold); today's training, food left and proposals sit below | 3 | 3 | **9** | P1; `TodayScreen.kt:302-320`, `TodayFoldTest.kt:25-40` |
| 3 | Weight, the stated problem, is not on Vandaag (Week foot, Presteren card) | 3 | 3 | **9** | P2, F6; `PlanScreen.kt:215,223`, `DetailV4.kt:185` |
| 4 | "kcal left" is below the fold; a snack-time glance needs a scroll | 2 | 4 | **8** | Inv §2.2 Eten row "0 (↓)" |
| 5 | Logging a known planned meal costs 4 taps | 2 | 3 | **6** | F3; `FoodAdd.kt:117-175` |
| 6 | Gepland and other doors switch tab and lose the back stack (5 jumps) | 2 | 3 | **6** | P9; Swift:668, `TodayPlan.kt:99-101`, SVC:117 |
| 7 | Check-in is mid-scroll between Eten and the proposals; proposals it triggers land lower still | 2 | 3 | **6** | P1, P5; `TodayScreen.kt:647` |
| 8 | Target, pace and weight trend are on different screens; the weekly "am I on track" needs 3 places | 2 | 2 | **4** | F6; `FoodTarget.kt:75`, `WeightRow.kt:49` |
| 9 | Coach chat has no fixed home; not-configured model closes the food sheet and opens Settings on a 0.6 s timer | 2 | 2 | **4** | P11; SVC:121, Swift:481-490 |
| 10 | Inconsistent chrome: empty or "Vandaag" nav titles on pushed pages, five tab-root header patterns, gear missing on Trainingen | 1 | 3 | **3** | P13, P17, P18 |
| 11 | Workout detail is an in-screen swap without native back or edge swipe | 1 | 3 | **3** | P15; `WorkoutsScreen.kt:116-118` |
| 12 | No first-run guidance; missing Garmin key shown only in Settings (score is low for the creator, **blocking** for the invited athlete) | 3 | 1 | **3** ⚑ | P8, F9; `CoachSettings.kt:133-137` |
| 13 | Coach profile (goal, weight goal, pace, meal slots), the core of the coach, is 3-4 taps deep in Settings | 2 | 1 | 2 | P6; `CoachSettings.kt:236-238` |
| 14 | How-you-feel split: check-in on Vandaag, body map and journal in Dagboek; a new spot ≈7 taps | 2 | 1 | 2 | P5, F8 |
| 15 | Some screen state resets when the view controller is recreated (journal, body, workout pager, days) | 1 | 2 | 2 | P22 |
| 16 | "Wat werkt" has 5 entrances; "Week" means two things | 1 | 2 | 2 | P4, P19 |
| 17 | Setup content on daily surfaces (Koppelingen/Coachprofiel doors, "Geen agenda gekoppeld" on Week) | 1 | 2 | 2 | P7 |
| 18 | Settings is one sheet of ~18 pages incl. admin | 1 | 1 | 1 | P12 |

⚑ = rank by persona: #12 is the top pain for the invited athlete's first day.

---

## 4. Jobs-to-be-done (ranked) and the home screen

| Rank | Job (when … I want … so I can …) | Inv | Why this rank |
|---|---|---|---|
| 1 | **Through the day**, log what I eat in seconds and see what's left, so I stay on target | J2 | Several times a day; feeds the adaptive target; the stated MyFitnessPal gap |
| 2 | **Each morning**, know what to do today (workout or rest, adjusted to how I am) | J1 | Daily; "I really need the garmin coach to be a coach" |
| 3 | **Every day / week**, see if my weight is moving toward my goal at my pace | J5 | Stated #1 problem; weigh-in daily, target reviewed weekly |
| 4 | **When I feel off**, tell the coach in a few taps and get the plan adjusted | J4 | Daily check-in ("10 seconds", mission); proposals follow it |
| 5 | **On Sunday**, review and accept a week that fits my calendar, fixed sessions and meals | J3 | Weekly, but it drives every daily item |
| 6 | **After a session / over weeks**, understand how my body responds (USP) | J6 | The product's USP (`mission.md`), but weekly or slower (D33) |
| 7 | **When sore**, look after the spot and keep strength progressing safely | J7 | Episodic |
| 8 | **Once**, set it up and keep connections healthy | J8 | Rare for the creator; the gate for the invited athlete |

### 4.1 The home screen must answer, in the first 3 seconds (393×852, no scroll, AX-default type)

1. **What do I do today?** Today's planned workout (or rest) with its time, qualified by how I am: one readiness
   word or verdict line, not three equal domain answers. The verdict stays as the "so what" for the plan (USP 2:
   "your verdict next to the sensor's"), but as a qualifier.
2. **How much can I still eat?** kcal left + protein to go, with **the log action within thumb reach** (one tap to the
   methods).
3. **Is my weight going the right way?** Latest weight or 7-day average, with trend direction against the goal pace.
4. **Is anything waiting for me?** Exactly one prompt, by priority: unanswered check-in → open proposal → Sunday draft →
   missing key/setup (blocked state, Res §3.4). One, not a stack (Oura "One Big Thing", Res §1.1).

Everything else on Vandaag is below the fold or elsewhere. Constraint: `TodayFoldTest` must be rewritten to pin these
four items, not deleted (C4). Reuse existing words (Fits list rows, `FoodRow`, `WeightRow`, `PlannedRow`) before
adding any to ADR 0024 (brief §4).

### 4.2 Depth budget

| ≤ 1 tap from any tab root | 1 tap from Vandaag | 2+ taps deep (fine) |
|---|---|---|
| Food add sheet (method chosen in the sheet; barcode one more tap) | Eten day page; today's workout detail (pushed, no tab switch); weight + target page; check-in answers (inline, 0 extra); proposal accept/keep (0 extra) | Domain pages Presteren/Herstel/Slaap, Alle cijfers, Fitter of voorzichtig, Verloop, day details, Wat werkt, workout history and comparison, Kracht exercises, spot pages and exercises, body map, Dagdoel 8-week history, coach profile, Koppelingen, Taalmodel, Garmin key, account, admin, Over |
| Coach chat, same position everywhere (WCAG 3.2.6, Res §3.3) | Sunday draft review (when a draft waits) | |

---

## 5. Success criteria (measurable; iPhone 393×852 unless noted; "taps" = taps from a cold launch, camera excluded)

| # | Metric | Today | Target |
|---|---|---|---|
| S1 | Taps to reach the food methods | 2 (Vandaag), more elsewhere | **1 from every tab root** |
| S2 | Barcode log of one item, start to logged | 5-7 | **≤ 4** (add → scan → confirm amount → log) |
| S3 | Log the planned meal | 4 | **≤ 2** |
| S4 | Log 3 breakfast items in one session | ≈ 10-12 | **≤ 7**, the sheet stays open between items (D56 kept) |
| S5 | After logging, back where I started | Klaar + back (2) | **0 extra**: closing the sheet returns to the origin |
| S6 | Today's workout, kcal left, weight trend, waiting prompt visible without scroll | 0 of 4 fully above the fold | **4 of 4** (pinned by the rewritten fold test) |
| S7 | Taps to open today's workout detail | 1 + tab switch | **1, pushed, back returns to Vandaag** |
| S8 | Cross-tab jumps that break back navigation | 5 | **0** |
| S9 | Morning check-in (energy + 1 spot follow-up) | 2 taps + scroll | **≤ 2 taps, no scroll when unanswered; ≤ 10 s** (mission) |
| S10 | Accept the Sunday draft from launch | 2-3 | **≤ 2** |
| S11 | Weekly "on track?" (target + pace + weight trend) | 2-3 screens | **1 screen, ≤ 2 taps** |
| S12 | Coach chat from any tab root | 1-2, location varies | **≤ 2, one fixed position** |
| S13 | Invited athlete: login to "Garmin key saved" | gear-hunt, ≥ 3 taps, no prompt | **guided from Vandaag; never needs to find Settings** |
| S14 | Pushed pages with a wrong or empty nav title | ≥ 7 routes (P17) | **0**; native back + edge swipe everywhere (P15) |
| S15 | Feature reachability (Inv §2 checklist) | 100% | **100%** |
| S16 | AX5 Dynamic Type, VoiceOver | partly verified | S6 items readable without truncation at AX5 (may scroll); VoiceOver reads them in S6 order; all targets ≥ 44 pt; WCAG 2.2 AA both themes |

Daily-budget goal: **≤ 20 taps** for the §2 day (today ≈ 25-40).

---

## 6. Usability test script (the user runs it on their own phone, ~15 min)

**Setup.** iOS Screen Recording on (Control Centre), so taps can be counted afterwards. Use real data on your server,
or the stub stack for the first-run task. Run it once on the current build and once on the redesign, at a moment that
fits the task (task 1 in the morning). Say out loud what you look for. Don't explore first.

| # | Task (read it, then start) | Record | Pass |
|---|---|---|---|
| 1 | Cold launch. Within 3 seconds, say: today's training, kcal left, is your weight going the right way? Then look away. | Seconds to answer all three; any scroll? | All three in ≤ 3 s, no scroll (S6) |
| 2 | Answer today's check-in (energy + any spot). | Taps, seconds | ≤ 2 taps, ≤ 10 s (S9) |
| 3 | You just ate a packaged yoghurt: log it by barcode. | Taps (excluding the camera), errors | ≤ 4 (S2); you end where you started (S5) |
| 4 | You ate tonight's planned dinner: log it. | Taps | ≤ 2 (S3) |
| 5 | Breakfast was bread, cheese and coffee: log all three (any method). | Taps, time, did the sheet close by mistake? | ≤ 7 taps (S4) |
| 6 | Open today's workout, then go back with the edge swipe. | Taps; where did back land? | 1 tap, back to Vandaag (S7, S8) |
| 7 | Ask the coach to move tomorrow's session, starting from the Trainingen tab. | Taps to the composer; did you hesitate? | ≤ 2 (S12) |
| 8 | Check whether you're on track for your weight goal this week. | Screens visited | 1 screen (S11) |
| 9 | (Sunday) Accept next week's plan. | Taps from launch | ≤ 2 (S10) |
| 10 | Find where to rotate your Garmin key, then cancel. | Taps, wrong turns | Found without help |
| 11 | (Optional, fresh stub account) Log in as a new user and get to a working Garmin key. | Wrong turns, did you open Settings yourself? | Guided (S13) |
| 12 | Repeat tasks 1 and 3 with the largest text size (Settings › Accessibility › Larger Text, max) and once with VoiceOver for task 1. | Truncation; reading order | S16 |

**After the session**, one line each: what was slowest? what did you look for and not find? what would you remove from
Vandaag? Note one "typical day" in your own words. That replaces the inferred frequencies in Inv §3 (Facts 16).

---

## 7. Directions for the other proposals (research view, not decisions)

- **Food is the engine.** A global add reachable from every tab root (toolbar item or tab-bar bottom accessory, never
  a tab; HIG, Res §3.1, §4.3) is the single biggest win (#1, #4, #5, S1–S5).
- **Vandaag becomes "today's plan + numbers + one prompt".** The readiness verdict stays as a qualifier line; the three
  domain answers move one level down. This changes D40/D54 and `TodayFoldTest`, so it needs an ADR 0024 entry.
- **Weight and target together** on one "on track" page, summarised on Vandaag (#3, #8).
- **No tab jumps.** Detail pages push in the current stack (#6).
- **The coach has one home.** The chat sits in one consistent place, and proposals stay inline on Vandaag and Week
  (Res §4.6).
- **First run and blocked states on Vandaag** for the invited athlete (#12); setup leaves the daily surfaces (#17).
- **Web impact:** the Vandaag reorder and a global add both diverge from the web's D40/D54 layout until the web
  follows (brief §7). Tab changes touch C3 (ADRs 0021/0022, `TabTest`).
