# Onboarding proposal: the coach shows you around (conversation, cards, trust)

- Designer angle: conversational, coach-led onboarding that has to earn trust before it asks for a credential.
- Status: proposal (2026-12-05). No production code, ADR, REST or schema change. Brief: `brief.md`.
- Mock: `mock-coach.html` (static, synthetic, v4 tokens), shots in `shots-coach/`.

**In one line:** the coach introduces himself in fixed, honest words and walks you through three chapters: **Garmin**
(a trust card, then the key form), **Wat je gebruikt** (one card with three switches), **De coach** (the existing
consent, with a "Gaat mee" list that follows your switches). Your first Garmin sync runs during the second and third
chapters. The wait goes to *kennismaken*: the intake is the useful thing to do while your data comes in. Vandaag works
from minute one through the check-in. "Liever een formulier" gives you the same steps as a plain page at any point.

---

## 1. Research: guided, conversational and trust-first onboarding

I picked ten references: six apps (Noom, Duolingo, Runna, Freeletics, Oura, 1Password), two trust patterns (Plaid
Link, Apple's permission rules), the Claude signup and Intercom's chat-versus-form test. Where I only read a
description and did not see the screen, I say so.

### 1.1 Noom: a long quiz that explains every sensitive question
- Source: RevenueCat teardown of the web-to-app funnel, https://www.revenuecat.com/blog/growth/web-to-app-onboarding-funnel
  (described with screenshots in the article; I read the write-up and did not go through the funnel myself). Also
  https://www.justinmind.com/blog/ux-case-study-of-noom-app-gamification-progressive-disclosure-nudges/.
- **How the guide talks:** warm, "we", never judging. After a vulnerable answer comes a pause screen: "Thank you for
  sharing. That's an important and hard first step."
- **When a form beats a chat:** it is a form in a chatty voice: one question per screen with sliders and multiple
  choice. The tone is conversational, the input is structured.
- **Explaining sensitive data:** the reason sits on the same screen as the question (sex assigned at birth → how
  hormones affect metabolism). The teardown says that is why people share more.
- **Progress:** "Question X of 10" inside each block, plus loaders ("calculating your plan").
- **What goes wrong:** up to 113 screens (10–15 minutes), the same reassurance for every health condition, no "I don't
  know" for weight, and the product itself is never shown before the paywall.
- **For us:** put the reason next to the request (the key, the consent list). Not the length and not the fake
  "calculating" loaders.

### 1.2 Duolingo: product first, account later, a guide that speaks in short lines
- Source: https://goodux.appcues.com/blog/duolingo-user-onboarding (described with screens). On the delayed sign-up
  test: https://taplytics.com/blog/duolingo-ab-test-onboarding (secondhand; it traces back to one interview with the
  former VP of Growth).
- **How the guide talks:** Duo greets you, then asks one motivation question ("Why are you learning a language?") and
  your level. Short lines, one decision at a time.
- **Form vs chat:** choices are big tappable options. Nothing is typed.
- **Credential:** the account is created **after** the first lesson, when you have something to save. Moving sign-up
  back a few steps is reported to have raised daily actives by about 20 %.
- **Progress:** a progress bar per lesson, filled on completion (goal-gradient effect).
- **What goes wrong:** the mascot can guilt-trip (the article calls the tone "slightly guilt-trippy"). A mascot
  breaks our anti-patterns: decisions.md D41 says "no avatar, sparkle, robot".
- **For us:** give something useful before the hard step. Our hard step (the Garmin key) cannot move later, because
  nothing works without data. What *can* move is everything that is not needed for day one (calendars, Mealie,
  notifications, carbs): they become offers in context (§3.3.4).

### 1.3 Runna: a coach-plan app whose setup feeds the first session, and suggestions you accept
- Source: Runna support, https://support.runna.com/en/articles/15231838-how-does-runna-build-your-training-plan-around-your-current-fitness
  (primary text). Screens catalogued by https://screensdesign.com/showcase/runna-running-training-plans (I saw the
  catalogue description, not the full flow).
- **How the guide talks:** plain questions (how long since you last ran, how often you exercise, which kind), used
  "to make sure your very first session is appropriate".
- **Form vs chat:** a questionnaire, not a chat. That is right for known inputs (the long-run day, the plan length).
- **Progress:** stepwise screens toward "your plan".
- **Coaching after setup:** "Runna may suggest increasing or decreasing your pace targets … You can choose whether to
  accept these suggestions." This is the same contract as our action cards (ADR 0025 "Klaarzetten, ik tik").
- **What goes wrong:** the questionnaire is long, and the reviews note that you only see the value after the setup
  and a paywall.
- **For us:** state the change contract during onboarding ("Ik verander niets zonder jouw tik") and show one sample
  card. Then the first real card is familiar.

### 1.4 Freeletics Coach: questions → "Building your plan"
- Source: https://www.freeletics.com/en/blog/posts/how-freeletics-coach-gets-you/ (Freeletics' own text) and the UX
  review on https://screensdesign.com/showcase/freeletics-workouts-fitness (described, not seen).
- **How the guide talks:** "the Coach" is a persona. It asks gender, goal, fitness level, age, height, weight, then
  plays a "Building your plan" animation. After each workout you rate the intensity: "Help the Coach fine-tune your
  future training sessions by rating the intensity of each workout."
- **What goes wrong:** a long, high-commitment flow before any value, and claims like "90% accuracy from week one".
- **For us:** let the coach keep learning after onboarding (our check-in and the feel question of ADR 0031 do
  this), so onboarding can stay short. Never claim accuracy; say "nog N dagen tot ik weet wat normaal is voor jou".

### 1.5 Oura: honest about the learning period
- Source: Oura support, https://support.ouraring.com/hc/en-us/articles/360058599753 (primary text).
- **How it talks:** "At first, the app uses population averages to generate insights. Over time, it builds a unique
  baseline from your own patterns." "It usually takes 2–4 weeks … If there's not enough data yet, you'll see a message
  letting you know that your long-term metrics are still calibrating."
- **What goes wrong:** "calibrating" is a machine word, and the user has to find the explanation in a help article.
- **For us:** we can do better than Oura. Garmin keeps history and our backfill fetches it newest first (ADR 0001
  §sync, `docs/adr/0001-architecture.md:88-90`), so most people have a known "normal" within minutes. Only someone
  with a new watch waits days, and the coach says exactly how many, in the existing words
  (`frontend/lib/i18n/nl/status.ts:204` "Nog N dagen tot we weten wat normaal is voor jou").

### 1.6 1Password: explain why the secret exists and who can see it
- Source: https://support.1password.com/secret-key-security/ and https://support.1password.com/emergency-kit/
  (primary text; I did not see the setup screens).
- **How it talks:** blunt and specific. Without the Secret Key "no one can access your 1Password data – including
  you". Staff state that the key "isn't stored by us at all".
- **Credential explanation:** what it is, where it lives, who can and cannot see it, what happens if you lose it.
- **What goes wrong:** the community threads show people do not understand why they need a second secret: the "why"
  arrives after the request.
- **For us:** the trust card names exactly four facts before the key field (read-only, only yours, never shown
  again and never to the coach, revoke any time), and who runs the server (§3.4).

### 1.7 Plaid Link: data scopes, then "Why is this needed"
- Source: Plaid's Data Transparency Messaging guide, https://plaid.com/docs/link/data-transparency-messaging-migration-guide/
  (primary docs; I read the docs, not a live Link session); credentials: https://support-my.plaid.com/hc/en-us/articles/4410324401047-Does-Plaid-have-access-to-my-credentials-.
- **What it shows:** above "Continue", a list of data **scopes** in plain words ("Account and balance info",
  "Transactions"). A "Learn more" link opens a half-pane, "Why is this needed", with at most three use cases ("Track and
  manage your finances"). Credentials are never shared with the connected app.
- **What goes wrong:** the "why" hides behind a link, and the exact consent copy is up to each app, so it varies.
- **For us:** our consent already has the scope list ("Gaat mee" / "Nooit", D42). The new step is a third line,
  **"Staat uit"**: it lists what does *not* go because you switched it off, so the scope visibly follows your choices.

### 1.8 Apple: ask in context, and pre-alert screens with one honest button
- Source: Apple HIG, Privacy, https://developer.apple.com/design/human-interface-guidelines/privacy and Onboarding,
  https://developer.apple.com/design/human-interface-guidelines/onboarding (primary text, read through Apple's JSON
  feed of the same pages).
- Quotes: "Ideally, wait to request permission until people actually use an app feature that requires access."
  "Avoid requesting permission at launch unless the data or resource is required for your app to function." For a
  pre-alert screen: "Include only one button and make it clear that it opens the system alert … Use a term like
  'Continue' or 'Next'", and never "Allow" on your own button. Onboarding: "design a flow that's fast, fun, and
  optional", "Teach through interactivity", "Postpone nonessential setup flows or customization steps. Provide
  reasonable default settings", "If you let people skip … make sure it's easy for people to find if they want to view
  it later … in a help, account, or settings area".
- **For us:** the Garmin key *is* required to function, so it belongs in onboarding with its reason. Notifications,
  calendars and Mealie are not, so they wait for their moment. The trust card has one button, "Sleutel invullen". It
  opens the form and says nothing like "Toestaan".

### 1.9 Claude (signup): the data choice is made during signup and can be changed in settings
- Source: Anthropic, https://www.anthropic.com/news/updates-to-our-consumer-terms (primary text): "If you're a new
  user, you can select your preference in the signup process … You can change your choice in your Privacy Settings at
  any time." Screens: https://screensdesign.com/explore/apps/claude/onboarding/ (catalogue: a name prompt, a
  training-preference toggle with Continue; seen as catalogue thumbnails only).
- **How it talks:** the assistant does not speak during setup. The name and the data choice are plain screens with
  Continue, and the chat starts empty.
- **Form vs chat:** consent is a **form**, not a chat turn. It should be: it is a legal choice that needs to be
  readable and reversible.
- **For us:** keep consent as the existing D42 card (a form inside the conversation), never a "say yes in the chat".

### 1.10 Intercom: the form inside the conversation beats both the pure chat and the overlay form
- Source: https://www.intercom.com/blog/why-forms-arent-dead-yet (primary text, with their test of three variants for
  a qualification bot). Supporting: https://smashingmagazine.com/2019/05/chatbots-forms-mobile (opinion, quotes
  BotAnalytics: "About 40 percent of [chatbot] users never get past the first text and another 25 percent drop off
  after the second message"). Also https://uxplanet.org/ai-chat-or-not-if-its-a-form-it-should-stay-a-form-0294c59332d6.
- Pure chat: tiring, hard to skip, it "required more mental load than traditional GUIs". Overlay form: efficient but
  intrusive. **Form within the conversation:** "It clearly signals the interaction as being optional"; testers
  finished in seconds.
- **For us:** this is the core pattern. The coach talks in two or three short lines, then **one card holds the whole
  decision** (three switches, or the four key facts, or the consent). No question-by-question chat, and no typing.

### 1.11 What I take, what I refuse

| Take | From | Where in our flow |
|---|---|---|
| The reason sits next to the request | Noom, 1Password, Apple purpose strings | Trust card before the key field; "Uit betekent" under every switch |
| One card holds the whole decision inside the conversation | Intercom | Each chapter is 2–3 coach lines + one card |
| Scope list that follows your choices | Plaid DTM | Consent gets "Staat uit" beside "Gaat mee" / "Nooit" |
| Non-essential setup waits for its moment | Apple HIG, Duolingo | Calendars, Mealie, notifications, carbs become offers in context |
| Honest learning period, in numbers | Oura (done better) | "64 van 180 dagen binnen", "Nog 9 dagen tot ik weet wat normaal is voor jou" |
| Suggestions you accept, explained up front | Runna | "Ik verander niets zonder jouw tik" + one sample card |
| Changeable later in settings, findable | Apple HIG, Claude | Instellingen › Wat je gebruikt + asking the coach |

| Refuse | Why |
|---|---|
| Mascot, avatar, animated typing dots, typewriter text | D41; fake typing makes a chat slower than a form (Intercom) and reads as generated |
| Question-by-question chat for known inputs | Intercom; BotAnalytics drop-off; a form is faster for known fields |
| "Calculating your plan" loaders and success confetti | System §7 "Never: … confetti"; a fake wait is a lie |
| A secret typed into the chat | A chat message goes to the language model; a key must never (ADR 0025 §2 "Never an action: secrets") |
| Unskippable steps (except the password the server enforces) | Apple HIG "optional"; ADR 0021 R15.4 "every step skippable" |

---

## 2. What exists today (verified in the code)

| Fact | Where |
|---|---|
| Invite = the admin creates a username + initial password; first login forces a password change (web page, app form) | `frontend/components/auth/LoginForm.tsx:60-73`; ADR 0019 U9 (`docs/adr/0019-multi-user-data.md:193`); ADR 0021 R33; `mobile/shared/.../state/SettingsForms.kt:507` (`PasswordForm(initial)`) |
| A first-time checklist exists: `GET /api/setup` with steps `GARMIN_KEY, GOAL, MEALIE_SERVER, MEALIE_TOKEN, CALENDAR, COACH_MODEL, COACH_ON`, `show` = not dismissed and something open; `POST /api/setup/dismiss` | `backend/app/src/main/kotlin/dev/garmincoach/app/coach/ServerSetup.kt:56-93` |
| Web: `/setup` is shown once after login, rows link to the existing forms, "Niet meer tonen" / "Naar je week" | `frontend/components/setup/SetupView.tsx:20-30, 86-141`; offer in `frontend/components/status/TodayView.tsx:163-181` |
| App: "Aan de slag · n van m" row at the top of Instellingen while steps are open | `mobile/ui/.../screens/settings/SettingsScreen.kt:153-159` |
| Tabs: Vandaag · Coach · Eten · Week · Verloop; toolbar `[Instellingen] [+]`, and `+` opens the food add sheet | `mobile/ui/.../ui/App.kt:67-68`; `frontend/components/ui/AppShell.tsx:19-23`; ADR 0024 §4.2 (`docs/adr/0024-app-redesign.md:108-116`), `:47` |
| Coach on/off = `coach_profile.enabled`; turning it on is the consent | `backend/app/.../web/CoachProfileController.kt:177`; app `mobile/shared/.../api/PlanDto.kt:183` |
| The coach also needs a model connection **per user** (own key; env applies to the owner only) | ADR 0021 R16 (`docs/adr/0021-week-planner-coach.md:762-786`) |
| Consent words "Gaat mee" / "Nooit" / "Je kunt hem altijd uitzetten…" | `frontend/lib/i18n/nl/week.ts:139-144`; D42 (`docs/design/v4/decisions.md:525`) |
| The coach opens the intake himself in an empty conversation (R37), "De coach leert je eerst kennen." | ADR 0021 R37 (`docs/adr/0021-week-planner-coach.md:980-1010`); `week.ts:132-133` |
| Chat is a transcript: no avatar, no dots, no fake first coach message | D41 (`docs/design/v4/decisions.md:515-523`) |
| Action cards: title, lines, confirm + "Niet nu", done text; server-rendered | ADR 0025 §2, §5–7; `frontend/components/chat/ActionCards.tsx:31-113`; `mobile/ui/.../screens/plan/CoachActionCard.kt:34-64`; kinds `backend/core/.../coach/CoachActions.kt:29-33` |
| The coach may never act on secrets, account, users or **coach on/off** | `docs/adr/0025-coach-as-hub.md:46` |
| Daily note is skipped when the coach is off, has no consent or no model | `docs/adr/0027-daily-coach-note.md:40` |
| Garmin key form words, "Eerste synchronisatie starten" after save | `frontend/lib/i18n/nl/settings.ts:58-73`; app `SettingsForms.kt:31-41` |
| Per-user key lives in a file on the server under the user's id; one writer | ADR 0019 U5 (`docs/adr/0019-multi-user-data.md:144-153`) |
| Backfill runs newest first, resumes, and status per stream is readable | `docs/adr/0001-architecture.md:88-90, 130` (`GET /api/sync/status`) |
| Learning words exist: "We leren je kennen", "Je cijfers zie je al, nog zonder oordeel…", "Nog N dagen…" | `frontend/lib/i18n/nl/status.ts:22, 129, 204` |
| Notifications: master switch + five types (workout, weighIn, bodyCheck, garmin on; week off); the app never subscribes a device (no APNs) | `mobile/shared/.../api/NotifyDto.kt:13-15, 33-39, 43-60` |
| Carb guide is an existing opt-in switch (default off) | `PlanDto.kt:207-208`; `frontend/lib/i18n/nl/food.ts:251-252` |
| Weight direction (LOSE/HOLD/GAIN, null = not chosen) and the weigh plan | `PlanDto.kt:200-213`; ADR 0022 F23, F25 |
| Feedback shows only when the server has it on | `SettingsScreen.kt:172` |

**What is missing for the owner's request:** there are no per-user switches for Eten, Week or Gewicht. Today a person
who does not track food still gets the Eten tab, the `+` and food talk from the coach. The checklist is a list of
links, not an interactive onboarding. It is web-led, and in the app it is a settings row.

---

## 3. The proposal

### 3.1 Principles
1. **The coach introduces, the card decides.** Two or three short coach lines, then one card holds the decision
   (Intercom). No question-by-question chat and no typing in onboarding.
2. **Honest voice.** Before a language model is connected and allowed, the coach speaks in fixed words written by us,
   and they appear at once, without typing dots. When the model takes over, a hairline says so: "Vanaf hier schrijft
   de coach zelf · Google Gemini". The fixed words live on the onboarding screen and **never** enter the Coach
   conversation, so D41 ("the client cannot speak for the model") still holds for the chat (§3.11).
3. **The reason sits next to the request.** The key gets four facts first. Every switch says what "uit" means.
   Consent lists what goes, what never goes, and what does not go because you turned it off.
4. **Only what day one needs.** The key and three switches are asked now. Calendars, Mealie, notifications and carbs
   wait until the moment they help (Apple HIG).
5. **Never a dead end, never a trap.** "Later" at the top of every step; "Liever een formulier" at any point; resume
   on any device at the same step; everything is in Instellingen afterwards, and the coach can change it on request.

### 3.2 The flow, step by step (iPhone, iPad and web: same steps, same words)

App: a full-screen cover over the tab shell (iPad: a 580 pt form sheet centred, as Settings). Web: the page `/welkom`
in the 38rem settings column; at ≥ 900 px a live preview column sits on the right (§3.7). Top bar on every chapter:
**Later** (top-leading, plain ink 600), a **cairn of three stones** as progress in the principal slot (the done stone
filled ink, the current one outlined ink, the next ones outlined `edge`; spoken "Stap 2 van 3, Wat je gebruikt").

| # | Step | The coach says (fixed words) | You tap | Skip / back |
|---|---|---|---|---|
| 0 | **Inloggen + eigen wachtwoord** (exists) | — (server-enforced, ADR 0019 U9) | Inloggen; Wachtwoord opslaan | Not skippable (server gate) |
| 1 | **Welkom** | "Hoi Eva, ik ben je coach." · "Ik kijk naar wat je horloge meet en naar hoe jij je voelt, en zeg je elke ochtend in één zin wat je vandaag kunt." · "Eerst drie dingen, een paar minuten:" + the three chapters as a short list | **Begin** · "Liever een formulier" | Later → Vandaag (prompt slot "Aan de slag") |
| 2 | **Garmin** (chapter 1) | "Je cijfers komen uit Garmin Connect. Daarvoor heb ik je eigen Garmin-sleutel nodig." · trust card (§3.4) | **Sleutel invullen** (opens the key form sheet) · "Hoe maak ik een sleutel?" | Later: chapters 2–3 still work; Vandaag says "Nog geen gegevens" with the key row |
| 2b | Key saved | "Je sleutel werkt. Ik haal nu je gegevens op, de nieuwste eerst. Je kunt intussen gewoon verder." + live line "Ophalen · 3 van 180 dagen binnen" | (auto-continues after 1 s, or **Verder**) | — |
| 3 | **Wat je gebruikt** (chapter 2) | "Wat wil je dat ik bijhoud? Je advies, de check-in en Verloop zijn er altijd. De rest kies je zelf." · switch card (§3.3) | three Uit \| Aan switches, **Klopt zo** | Later = the defaults are kept |
| 3b | Confirmation | Built from the choices, e.g. "Goed. Ik maak elke zondag een weekplan. Over eten en je gewicht begin ik niet; wil je dat toch, zeg het me of zet het aan in Instellingen." | "Aanpassen" (reopens the card) | Back = "Aanpassen" |
| 4 | **De coach** (chapter 3), model available | "Tot nu toe waren dit vaste zinnen. Om echt mee te denken, gebruik ik een taalmodel: Google Gemini." · consent card (§3.5) | **Zet aan** · "Zonder coach verder" | "Zonder coach verder" = coach off; Vandaag and the week still work (FALLBACK plan) |
| 4' | **De coach**, no model yet | "Om echt mee te denken heb ik een taalmodel nodig, met je eigen sleutel. Dat kan nu, of later in Instellingen › Coach." | **Taalmodel koppelen** (the existing model form as a sheet) · "Later" | Later = coach off for now |
| 5 | **Klaar** | Sync still running: "Klaar. Je gegevens komen nog binnen: 64 van 180 dagen. Zullen we intussen kennismaken? Dan weet ik wat je wilt bereiken." Sync done: "Klaar. Ik heb 180 dagen van je binnen, met 96 trainingen. Je advies van vandaag staat klaar." | Coach on: **Kennismaken** (→ Coach tab, R37 opening) · "Naar Vandaag". Coach off: **Naar Vandaag** | — |

Total for a person with a key at hand: 1 + 2 + 1 + 1 + 1 = about six taps and one paste.

**Resume.** "Later" at any point leaves onboarding without a question. Vandaag's prompt slot (ADR 0024 §1.5, the
existing "Aan de slag" priority) then shows "Aan de slag · 1 van 3 klaar ›", and Instellingen shows the same row on
top (`SettingsScreen.kt:153`). Both reopen onboarding **at the first open chapter, on any device** (server state, §3.10).
After "Klaar" the row disappears.

### 3.3 The switches: what you choose, the defaults, what "uit" means

#### 3.3.1 The three switches of chapter 2

| Switch | One line on the card | Preview (labelled "Voorbeeld", synthetic) | Default | "Uit" line on the card |
|---|---|---|---|---|
| **Weekplan** (ADR 0021) | Elke zondag een plan voor je week, rond je vaste trainingen. | "Di basketbal 20:00 · Wo yoga · Za rust" | **Aan** | Geen tabblad Week en geen plan op Vandaag. Ik maak geen weekplan. |
| **Eten** (ADR 0022, 0029, 0030) | Bijhouden wat je eet, met een dagdoel dat meegaat met je verbruik. | "Nog 820 kcal · nog 48 g eiwit" | **Aan** | Geen tabblad Eten en geen +. Ik begin niet over eten of calorieën. |
| **Gewicht** (ADR 0022 F23, F25) | Je gewicht uit Garmin, en wat je ermee wilt. When on: "Wat wil je?" [Afvallen \| Houden \| Aankomen], nothing preselected | "84,2 kg · daalt 0,4 kg per week" | **Uit** | Geen gewicht op Vandaag en geen weegherinnering. Ik begin niet over je gewicht. |

Below the switches, one line that updates as you switch: **"Je tabbladen: Vandaag · Coach · Week · Verloop"** (Eten
drops out of the line when Eten is off). It is plain text, not pills. What is always on is said by the coach line
above the card ("Je advies, de check-in en Verloop zijn er altijd"). The full footnote ("Altijd aan: je advies, de
check-in, plekken in je lichaam, Verloop met je trainingen en je dagboek.") sits in Instellingen and the plain form,
where there is room. On the phone the card has no title of its own: the chapter name in the top bar is its legend, so
"Klopt zo" stays above the fold (measured in the mock: iPhone 393 × 852).

Why these defaults:
- Weekplan **aan**: it costs nothing without the coach (FALLBACK plan from fixed sessions, `week.ts:144`) and gives
  Vandaag its "Gepland" row (D40).
- Eten **aan**: the dagdoel only adapts with logged days, and the `+` is the app's main action. It is one tap to turn
  off, and the card says the price ("Uit betekent…"). Open question Q3.
- Gewicht **uit**: weight is the most sensitive subject. Not everyone has a scale that sends to Garmin, and the
  weigh-in reminder is a notification nobody asked for yet. When it is on, the direction stays **unanswered** until
  you pick one: a preselected answer writes fake data (anti-pattern "Pre-picked answers"). Unanswered means HOLD for
  the calculation, as today (`PlanDto.kt:205`).

#### 3.3.2 What "uit" means across the product

| | Weekplan uit | Eten uit | Gewicht uit | Coach uit (chapter 3) |
|---|---|---|---|---|
| Tab / nav | Week hidden (app tab, web nav, ⌘ shortcut order follows) | Eten hidden; `+` leaves the toolbar; "Foto" leaves | — (not a tab) | **Coach tab stays** with the existing off state: one sentence + "Coach aanzetten" (D41). Open question Q2 |
| Vandaag | No "Gepland" row, no draft door, no Sunday prompt | No Eten readout, no "Gegeten" on planned meals | No Gewicht readout; /gewicht page hidden; Presteren keeps no weight row | No daily note (already so, ADR 0027 §2) |
| The coach | No week tools (draft, move, workout new/change); never brings up a plan | No food tools or cards (FOOD_LOG, FIXED_MEAL, FOOD_EDIT/DELETE, estimate); food leaves his context | No weight trend tool; weight and goal leave his context | Silent: no chat, no note, no estimates |
| **When you bring it up yourself** | He says once that it is off and offers a card to turn it on (§3.9) | Same | Same | — |
| Notifications | T5 "Je week" off | — | T2 weigh-in off (`WeighCadence.OFF`) | — |
| Consent list ("Gaat mee") | "je vrije tijden", "je recepten" leave it | "wat je at met de calorieën", "wat je beschrijft of fotografeert" leave it | "je gewicht" leaves it | — |
| Data | Kept; plans stop being made | Kept; nothing deleted | Garmin weight still synced and kept | Kept |
| Garmin sync | Unchanged: all streams, always (readiness needs them) | Unchanged | Unchanged | Unchanged |

"Off" never deletes data. Turning a feature back on brings back what was there. This is said once, on the settings
page (§3.9).

#### 3.3.3 Not switches, and why
- **Vandaag's advice, the check-in, body spots (ADR 0016), Verloop, Trainingen, Kracht, Dagboek:** these are the
  product (mission: "your verdict next to the sensor's"). Body spots are also a safety feature (the pain-aware coach
  holds weights for a sore spot). Kracht fills itself from the strength workouts Garmin reports and costs nothing when
  there are none.
- **Language:** stays in Instellingen. The onboarding follows the device language.

#### 3.3.4 Offers in context instead of onboarding steps (Apple HIG "postpone nonessential setup")

| Offer | When it appears | Where |
|---|---|---|
| Agenda's (ADR 0023) | The first weekplan is made | Coach line + link `settings` → Agenda's page; without the coach: Week's existing empty-calendar line (D49) |
| Mealie | Weekplan on, "Maaltijden in je plan" chosen in the intake, server has a Mealie address | Coach link to the Mealie page |
| Meldingen (ADR 0031) | The first workout after onboarding has synced (the feel question is the first useful push) | Web: the device opt-in on the Meldingen page. App: the types only, because the app cannot subscribe (`NotifyDto.kt:13-15`) |
| Koolhydraten voor je training (F22) | Eten on and the first session of ≥ 90 min synced | Coach card PROFILE `carbGuide`; Eten's settings |

Each offer is made **once** and is dismissible. It never repeats after "Niet nu". With the coach off, the same offers
appear as one item in Vandaag's prompt slot ("Aan de slag") until dismissed.

### 3.4 The Garmin key step: trust first, then the form

The **trust card** comes before the key field (1Password, Plaid, Apple pre-alert rules). It is set in the D42
label/value form, not as fine print:

```
Wat je sleutel wel en niet doet
Alleen lezen     We halen je gegevens op. We kunnen niets in Garmin veranderen of versturen.
Alleen van jou   Je sleutel en je gegevens horen bij jouw account. Anderen op deze server zien ze niet.
Nooit meer te zien  Na het opslaan tonen we de sleutel niet meer, ook niet aan jou. Hij gaat nooit naar de coach.
Altijd in te trekken  Verwijder hem in Instellingen › Koppelingen of in Garmin Connect. Dan halen we niets meer op.
─────
Deze server wordt beheerd door Anna.
[ Sleutel invullen ]            <- the one Primary; opens the form. Never "Toestaan".
Hoe maak ik een sleutel?  ⌄      <- plain disclosure: the existing hint (settings.ts:60-62), three short lines
```

Each claim is checked: read-only API (CLAUDE.md "Never … add write calls to Garmin"); per-user data and keys (ADR
0019, RLS, U5); never returned (ADR 0002, "never … a reader that returns the key"); never to the model (`week.ts:143`
"Nooit: … sleutels"); removal (`settings.ts:69-71`). I deliberately do **not** say "versleuteld": the per-user key is a
file on the server (U5), and an unverifiable claim would break the trust the card is for. The admin line is honest
about who runs the machine (open question Q6).

**The form** is the existing Garmin key form as a sheet (iOS: Annuleren top-leading, Opslaan top-trailing; web: inline
panel). It is unchanged apart from two things: paste is the normal path (D-rules: no reveal toggle, never prefilled),
and **after a successful save the first sync starts on its own** (today it is a second tap on "Eerste synchronisatie
starten", `settings.ts:73`). In the transcript, your side shows only "Sleutel opgeslagen", never the key.

**Errors** stay inline on the form: Garmin's own words for a rejected key (`GarminConnection.rejectedReason`,
`SettingsDto.kt:22-23`) under the existing invalid-key line. The coach does not comment on errors (one voice per
problem).

**A key in the chat.** A person may still paste a key into the Coach chat later. Proposed backend guard: a message
that looks like a credential (one long token without spaces, or matching the known key shapes) is not sent to the
model. The coach answers in fixed words: "Dat lijkt op een sleutel. Die stuur ik niet door; vul hem in bij Instellingen
› Koppelingen." (§3.10).

### 3.5 Chapter 3: the consent, now following your switches

The existing D42 card stays, with one added row. Example with Eten and Gewicht off:

```
Coach aanzetten
De coach gebruikt Google Gemini. Om je week te plannen en je vragen te beantwoorden, krijgt hij een samenvatting van je gegevens.
Gaat mee    je herstel, hoe je je voelde, je trainingen en hoe ze gingen (goed of zwaar, zonder je notities), plekken die je
            meldde, je dagboek, je doelen en wat je over jezelf schreef, je vrije tijden (zonder agendatitels) en wat je de coach vertelt
Staat uit   wat je eet en je gewicht: die gaan niet mee zolang ze uit staan       <- NEW
Nooit       je Garmin-gegevens zelf, je naam of e-mailadres, sleutels, wachtwoorden en agendalinks
Ik verander niets zonder jouw tik. Wat ik voorstel, zet ik klaar als kaart:     <- NEW, with one sample card
  ┌ Voorbeeld ─ Eten toevoegen · ontbijt, vandaag ──────┐
  │ Havermout · 60 g · 228 kcal          [Toevoegen] [Niet nu] │   (inert, labelled "Voorbeeld", not focusable as buttons)
  └─────────────────────────────────────────────────────┘
[ Zet aan ]   Zonder coach verder
Je kunt hem altijd uitzetten. Zonder coach maken we je week uit je vaste trainingen en je gewone ritme, en gaat er niets naar buiten.
```

The sample card shows a kind that is **on**. With Eten off it shows a body-spot card instead ("Lichaam vastleggen ·
Rechterkuit · Stijf, licht").

After "Zet aan" the onboarding finishes (step 5). The hand-over line "Vanaf hier schrijft de coach zelf · Google
Gemini" opens the Coach conversation. That conversation's first message is the existing R37 opening, written by the
model. The fixed onboarding lines do not appear in it.

### 3.6 First sync still running: what the coach says while it waits

The backfill is newest first, so the first days arrive in seconds to minutes. A full 180 days takes longer; I have no
measured time (ask the backend lead). The design does not promise a duration.

| State (from `GET /api/sync/status`) | Onboarding transcript | Vandaag |
|---|---|---|
| Key saved, nothing in yet | "Ik haal nu je gegevens op, de nieuwste eerst." · "Ophalen · 0 van 180 dagen binnen" | Top slot (where the daily note goes): "Ik haal je gegevens op. Zodra je laatste slaap binnen is, staat hier je advies." Verdict area reserved at its final height (static `band` blocks, no shimmer, §7 "Loading > 250 ms"); **the check-in works**: "Hoe voel je je?" |
| Recent days in, backfill < 28 days | line updates: "Ophalen · 12 van 180 dagen binnen" (re-read on step change and every 10 s while the onboarding is open; no polling elsewhere) | Today's numbers without a verdict, existing learning words: "Je cijfers zie je al, nog zonder oordeel." (`status.ts:129`) |
| Backfill ≥ 28 days (normal known) | "Je normaal voor slaap en HRV ken ik nu. De rest komt nog binnen." | Full Vandaag; the one-per-day entrance (§7) happens on this first verdict |
| Backfill complete | (step 5 text "Ik heb 180 dagen van je binnen, met 96 trainingen.") | — |
| Complete, but Garmin has < 28 days (new watch) | "Je horloge is nieuw voor mij: nog 9 dagen tot ik weet wat normaal is voor jou. Je cijfers zie je al." | Existing learning state (`status.ts:22, 204`) |
| Key rejected later / sync error | — (one voice: the existing Vandaag/Settings error lines and T4) | existing |

**When it finishes**, and only if the coach is on: one fixed, server-written line in the onboarding record (not the
model, not a chat message). It is shown as the Vandaag top slot until the first daily note replaces it: "Alles is
binnen: 180 dagen en 96 trainingen. Je advies staat hierboven." If the person has turned on notifications by then,
T4 ("Garmin-koppeling") is the natural carrier. That is an owner decision (Q8).

**Using the wait:** step 5's primary is "Kennismaken". The R37 intake needs no Garmin data to ask about goals, fixed
sessions and times, so the slowest part of the setup overlaps with the most personal part. This is the strongest
reason to make the onboarding coach-led.

### 3.7 "Mooi interactief": interactions, motion, preview, access

- **One card per chapter, alive while you decide.** Switching Eten to Uit swaps its preview line for its "Uit" line
  (150 ms crossfade, same height reserved, so nothing below moves) and drops "Eten" from the tab line. The confirmation
  sentence of step 3b is composed from the switches, so the coach visibly "heard" you.
- **Wide (iPad landscape, web ≥ 900):** a second column shows a **live mini Vandaag** in the real v4 components:
  rows appear and disappear as you switch (Gepland row, Eten readout, Gewicht readout) and the mini tab bar follows.
  It uses synthetic data, labelled "Voorbeeld". On the phone the tab line and the per-row preview carry the same idea
  without a second column.
- **Progress = the cairn.** Three stones, the product's own mark (the pull-to-refresh cairn, decisions.md:130-136).
  A stone appears **filled, at once**, when a chapter is done. It never loops, pulses or restacks (the D16 rule).
  Spoken "Stap 2 van 3". No percentage bar.
- **Messages appear at once.** Fixed words have no typing state, and the next chapter's lines appear when you finish
  the card (a 6 pt rise + fade, 200 ms, the verdict's easing). Reduce Motion: no rise, no fade.
- **Haptics:** selection on each switch; success **once**, on "Klaar". No confetti, no sound.
- **Back:** earlier cards stay in the transcript, collapsed to one line with "Aanpassen" until "Klaar". Tapping it
  reopens the card in place. iOS edge-swipe does nothing inside the cover (it is a cover, not a push). "Later" is the
  exit.
- **Keyboard and screen readers:** the transcript is a polite `log`; each coach line is spoken "Coach: …". Each card is
  a `fieldset` with its title as `legend`. Switches follow D72 (Uit \| Aan segmented, `radiogroup`, arrows move,
  Space selects) at 48 pt. Focus moves to the new card's legend when a chapter opens. At AX sizes the switch drops
  under its text (the `GcToggleRow` rule), and previews wrap and never truncate.
- **Dark/light parity:** only v4 tokens; the knob follows D72 (dark: knob `surface2` on track `bg`).

### 3.8 The plain form: "Liever een formulier"

Always one tap away (step 1, and in each chapter's top bar overflow), for people who dislike being talked to and for
fast re-setup. It is **one page in the settings column** with three groups and the same words without the coach lines:
`Garmin-sleutel` (status + the key form), `Wat je gebruikt` (the three switches with their "Uit" lines and the
direction track), `Coach` (the consent card, or "Taalmodel koppelen"), then "Klaar". It replaces today's `/setup`
checklist (`SetupView.tsx`) on the web and the app's setup status page. This form is also what Instellingen › Wat je
gebruikt shows later, so there is one component, not two.

### 3.9 Changing your choices later

**Instellingen › Wat je gebruikt** (new group, directly under Account; app sheet and web `/settings`):

```
Wat je gebruikt
Wat uit staat, verdwijnt uit je tabbladen en de coach begint er niet over. Je gegevens blijven bewaard.
Coach            Aan                         ›     <- pushes the coach page (consent, model): the coach cannot switch himself
Weekplan         [ Uit | Aan ]
Eten             [ Uit | Aan ]
Gewicht          [ Uit | Aan ]
  Wat wil je?    [ Afvallen | Houden | Aankomen ]   (only when Gewicht is on)
Altijd aan: je advies, de check-in, plekken in je lichaam, Verloop met je trainingen en je dagboek.
Opnieuw kennismaken                          ›     <- replays chapters 2–3 with your current values; never asks the key again
```

A switch saves on tap, D72 style, with the result line in the row ("Eten staat uit."). No Opslaan button.

**By asking the coach** (ADR 0025's mechanism, a new card kind; §3.10):

```
Jij:   Kan ik toch bijhouden wat ik eet?
Coach: Eten staat nu uit. Zal ik het aanzetten? Dan krijg je het tabblad Eten en de +, en help ik je met een dagdoel.
┌ Eten aanzetten ────────────────────────────────┐
│ Je krijgt het tabblad Eten en de +.             │
│ Wat je eerder bijhield, staat er nog.           │
│ [ Zet aan ]   Niet nu                           │
└─────────────────────────────────────────────────┘
→ done: "✓ Eten staat aan. Uitzetten kan hier of in Instellingen › Wat je gebruikt."
```

Rules for the coach:
- He may prepare **on** and **off** cards for Weekplan, Eten and Gewicht (and the weight direction, which is already a
  PROFILE field).
- He never prepares a card for **coach on/off**, keys, the model connection or notifications per device (ADR 0025 §2
  "Never an action"). For those he attaches the existing link `settings:coach` ("Coach-instellingen").
- With a feature off, he never brings it up himself (no note line, no suggestion). If **you** bring it up, he says
  once that it is off and offers the card. He does not repeat the offer in the same conversation after "Niet nu".

### 3.10 What it asks of the backend (high level, for the architect's ADR)

1. **Per-user feature switches** for `WEEK`, `FOOD`, `WEIGHT` (new). Coach on/off stays `coach_profile.enabled`, and
   the carb guide stays its own profile field. Read with the profile or a small features resource, written by the
   app, the web and the coach card. One source both clients use to hide tabs, readouts and the `+`.
2. **Onboarding state per user**: not started, at chapter n, done (and when). It extends or replaces `GET /api/setup`
   and `setupDismissedAt`, so app and web resume at the same chapter and the offer shows once on either client.
3. **Server-rendered onboarding words** (the coach lines, the confirmation sentence built from the switches, the trust
   card, the sync lines with numbers), NL + EN, with a parity test, as ADR 0025 §6 does for cards. Then app and web
   cannot drift. The words are fixed text: no model call.
4. **The coach respects the switches**: tools, read tools, context sections and the daily note leave out an off
   domain. The prompt rule is "off: never bring it up; when asked, say it is off once and offer the card". The consent
   list ("Gaat mee") is computed from the switches.
5. **A new card kind** for turning Weekplan, Eten or Gewicht on or off (ADR 0025 §2 table + §6 words). Executed by the
   same service as the settings switch.
6. **First-sync summary**: days in / days wanted and whether the normal is known, derived from `GET /api/sync/status`
   (`oldestSyncedDate`, `backfillComplete`). It can be computed client-side; a server field keeps both clients' wording
   equal. Plus the one "alles is binnen" line (fixed words) when the backfill completes.
7. **Notifications follow the switches**: T2 off with Gewicht, T5 off with Weekplan (no new type).
8. **A credential guard on chat input** (§3.4): a key-shaped message is not sent to the model.
9. **Auto-start the first sync after the key save.** A client can call `POST /api/sync` after the PUT, so this needs no
   server change.

### 3.11 Relation to existing decisions (to be ruled by the architect / design review)
- **D41 "no fake first coach message":** kept for the Coach conversation. Onboarding is its own screen, and its fixed
  lines are presented as the coach introducing the product, with an explicit hand-over ("Tot nu toe waren dit vaste
  zinnen" / "Vanaf hier schrijft de coach zelf"). This is an *addition* to D41, not a change to the chat.
- **ADR 0021 R15.4 / R16.6** (`/setup` checklist): replaced by onboarding + the plain form. Its steps stay, regrouped:
  GARMIN_KEY = chapter 1; GOAL = the Gewicht direction; COACH_MODEL + COACH_ON = chapter 3; MEALIE_* and CALENDAR
  become offers in context (§3.3.4). MEALIE_SERVER (admin) stays an admin row in Beheer.
- **ADR 0024 §4.2 tabs:** the tab set becomes conditional (Eten, Week). Order and ⌘ numbers follow the visible tabs;
  Launch still lands on Vandaag.
- **ADR 0025 §2:** one new kind (on/off for three features). "Never an action" is unchanged.
- **Notifications design D79:** unchanged; the opt-in moves into context.

### 3.12 Dutch words (draft; follows `glossary-nl.md`: je, sentence case, no exclamation marks, never "AI", "onboarding", "intake")

**Top bar and progress**
| Key (suggested) | NL |
|---|---|
| onb.later | Later |
| onb.form | Liever een formulier |
| onb.step | Stap {n} van 3 · {chapter} |
| onb.ch.garmin / onb.ch.features / onb.ch.coach | Garmin / Wat je gebruikt / De coach |
| onb.handover | Vanaf hier schrijft de coach zelf · {provider} |

**Step 1: Welkom**
| Key | NL |
|---|---|
| onb.hello | Hoi {name}, ik ben je coach. |
| onb.what | Ik kijk naar wat je horloge meet en naar hoe jij je voelt, en zeg je elke ochtend in één zin wat je vandaag kunt. |
| onb.plan | Eerst drie dingen, een paar minuten: |
| onb.plan.1 / .2 / .3 | Je Garmin koppelen / Kiezen wat je gebruikt / Of ik mag meedenken |
| onb.begin | Begin |

**Step 2: Garmin**
| Key | NL |
|---|---|
| onb.key.ask | Je cijfers komen uit Garmin Connect. Daarvoor heb ik je eigen Garmin-sleutel nodig. |
| onb.key.cardTitle | Wat je sleutel wel en niet doet |
| onb.key.readLabel / onb.key.read | Alleen lezen / We halen je gegevens op. We kunnen niets in Garmin veranderen of versturen. |
| onb.key.ownLabel / onb.key.own | Alleen van jou / Je sleutel en je gegevens horen bij jouw account. Anderen op deze server zien ze niet. |
| onb.key.hiddenLabel / onb.key.hidden | Nooit meer te zien / Na het opslaan tonen we de sleutel niet meer, ook niet aan jou. Hij gaat nooit naar de coach. |
| onb.key.revokeLabel / onb.key.revoke | Altijd in te trekken / Verwijder hem in Instellingen › Koppelingen of in Garmin Connect. Dan halen we niets meer op. |
| onb.key.admin | Deze server wordt beheerd door {admin}. |
| onb.key.enter | Sleutel invullen |
| onb.key.how | Hoe maak ik een sleutel? |
| onb.key.youSaved | Sleutel opgeslagen |
| onb.key.works | Je sleutel werkt. Ik haal nu je gegevens op, de nieuwste eerst. Je kunt intussen gewoon verder. |
| onb.sync.line | Ophalen · {have} van {want} dagen binnen |
| onb.next | Verder |

**Step 3: Wat je gebruikt**
| Key | NL |
|---|---|
| onb.feat.ask | Wat wil je dat ik bijhoud? Je advies, de check-in en Verloop zijn er altijd. De rest kies je zelf. |
| onb.feat.cardTitle | Wat je gebruikt (legend only on the phone; visible title on wide) |
| feat.off / feat.on | Uit / Aan |
| feat.example | Voorbeeld |
| feat.week / .line / .off | Weekplan / Elke zondag een plan voor je week, rond je vaste trainingen. / Geen tabblad Week en geen plan op Vandaag. Ik maak geen weekplan. |
| feat.food / .line / .off | Eten / Bijhouden wat je eet, met een dagdoel dat meegaat met je verbruik. / Geen tabblad Eten en geen +. Ik begin niet over eten of calorieën. |
| feat.weight / .line / .off | Gewicht / Je gewicht uit Garmin, en wat je ermee wilt. / Geen gewicht op Vandaag en geen weegherinnering. Ik begin niet over je gewicht. |
| feat.weight.ask | Wat wil je? (existing direction words: Afvallen / Houden / Aankomen) |
| feat.tabs | Je tabbladen: {tabs} |
| feat.always | Altijd aan: je advies, de check-in, plekken in je lichaam, Verloop met je trainingen en je dagboek. |
| onb.feat.done | Klopt zo |
| onb.feat.youChose | {on}{offPart} (e.g. "Weekplan · eten en gewicht uit") |
| onb.feat.confirm.* | Goed. {onSentence} {offSentence} — built from: "Ik maak elke zondag een weekplan." · "Ik help je bijhouden wat je eet." · "Ik hou je gewicht bij." · off: "Over {list} begin ik niet; wil je dat toch, zeg het me of zet het aan in Instellingen." |
| onb.edit | Aanpassen |

**Step 4: De coach**
| Key | NL |
|---|---|
| onb.coach.honest | Tot nu toe waren dit vaste zinnen. Om echt mee te denken, gebruik ik een taalmodel: {provider}. |
| optin.* | existing (`week.ts:54-55, 139-144`) |
| optin.offLabel / optin.offList | Staat uit / {list}: die gaan niet mee zolang ze uit staan. |
| onb.coach.tap | Ik verander niets zonder jouw tik. Wat ik voorstel, zet ik klaar als kaart: |
| onb.coach.without | Zonder coach verder |
| onb.coach.noModel | Om echt mee te denken heb ik een taalmodel nodig, met je eigen sleutel. Dat kan nu, of later in Instellingen › Coach. |
| onb.coach.connect | Taalmodel koppelen |

**Step 5: Klaar**
| Key | NL |
|---|---|
| onb.done.syncing | Klaar. Je gegevens komen nog binnen: {have} van {want} dagen. Zullen we intussen kennismaken? Dan weet ik wat je wilt bereiken. |
| onb.done.synced | Klaar. Ik heb {days} dagen van je binnen, met {n} trainingen. Je advies van vandaag staat klaar. |
| onb.done.noCoach | Klaar. Je advies staat op Vandaag zodra je laatste slaap binnen is. |
| onb.meet | Kennismaken |
| onb.toToday | Naar Vandaag |

**Vandaag, first sync and learning**
| Key | NL |
|---|---|
| today.firstSync | Ik haal je gegevens nog op, de nieuwste eerst. Zodra je laatste slaap binnen is, staat hier je advies. |
| today.firstSyncCount | {have} van {want} dagen binnen |
| today.normalKnown | Je normaal voor slaap en HRV ken ik nu. De rest komt nog binnen. |
| today.newWatch | Je horloge is nieuw voor mij: nog {n} {dag/dagen} tot ik weet wat normaal is voor jou. Je cijfers zie je al. |
| today.allIn | Alles is binnen: {days} dagen en {n} trainingen. Je advies staat hierboven. |
| today.resume | Aan de slag · {done} van 3 klaar (existing `setup.settingsRow` + `setup.progress` shape) |

**Instellingen › Wat je gebruikt and the coach card**
| Key | NL |
|---|---|
| feat.title | Wat je gebruikt |
| feat.lede | Wat uit staat, verdwijnt uit je tabbladen en de coach begint er niet over. Je gegevens blijven bewaard. |
| feat.savedOff / feat.savedOn | {Feature} staat uit. / {Feature} staat aan. |
| feat.replay | Opnieuw kennismaken |
| action.FEATURE_ON.title / FEATURE_OFF.title | {Feature} aanzetten / {Feature} uitzetten |
| action.FEATURE_ON.line.food | Je krijgt het tabblad Eten en de +. |
| action.FEATURE_ON.line.week | Je krijgt het tabblad Week en elke zondag een plan. |
| action.FEATURE_ON.line.weight | Je gewicht staat op Vandaag. |
| action.FEATURE.kept | Wat je eerder bijhield, staat er nog. |
| action.FEATURE_OFF.line.silent | Ik begin er niet meer over. |
| action.FEATURE_ON.confirm / OFF.confirm | Zet aan / Zet uit |
| action.FEATURE.done | {Feature} staat {aan/uit}. Terugzetten kan hier of in Instellingen › Wat je gebruikt. |
| chat.keyGuard | Dat lijkt op een sleutel. Die stuur ik niet door; vul hem in bij Instellingen › Koppelingen. |

### 3.13 Anti-pattern check (`design-anti-patterns.md`)
- **Avoided:** mascot or avatar (D41); typing dots and typewriter text; pill badges for the tab preview (plain text
  line); centred empty states (the Vandaag first-sync state is a left-aligned line in the note slot plus a reserved
  verdict area); "AI insight" framing (no sparkle, the model is named only where consent needs it); pre-picked
  answers (the weight direction starts unanswered); a lone "Loading…" (reserved layout, numbers in the sync line); a
  disclosure plus a second commit (switches save on tap in settings; in onboarding one "Klopt zo" for the whole card
  because the chapter needs a clear end); confetti.
- **Watch in build:** two ink buttons in one view. Step 4 has "Zet aan" as the only Primary; "Zonder coach verder" is
  Secondary; the sample card's buttons are drawn inert (outline only, labelled "Voorbeeld"), so D6 holds.
- **Proposed new entry:** "A chat-style onboarding that asks known fields one message at a time, with typing dots
  between them. It is slower than the form it replaces and it is the stock 'AI onboarding' look. Let the coach say
  two lines, then show one card with the whole decision."

---

## 4. Open questions for the owner (each with a recommendation)

| # | Question | Recommendation |
|---|---|---|
| Q1 | Does an invited user still need their **own** language-model key (R16, "Own key, I'm not paying for anybody else")? It is a second secret in onboarding. | **Keep R16.** Chapter 3 offers "Taalmodel koppelen" or "Later". Because the onboarding's coach lines are fixed words, the whole flow works without a model, and the person gets Vandaag, the check-in and a FALLBACK week. |
| Q2 | Coach off: hide the Coach tab, or keep it with the off state? | **Keep it** with the existing off state (D41: one sentence + "Coach aanzetten"). The coach is the heart (ADR 0024 §4.2), and it is the one way back that needs no settings knowledge. The other off features do hide. |
| Q3 | Default for **Eten**: aan or uit? | **Aan**, with the "Uit" line visible on the card. The dagdoel needs logged days and the `+` is the main action. If invited friends are mostly casual, switch the default to Uit; the design does not change. |
| Q4 | Default for **Gewicht**: aan or uit? | **Uit**, and when turned on, the direction starts unanswered. Weight is the most sensitive subject and not everyone sends weight to Garmin. |
| Q5 | Should the onboarding's coach lines say plainly that they are fixed words ("Tot nu toe waren dit vaste zinnen")? | **Yes.** It costs one sentence and it is the honest hand-over D41 asks for. It also makes the consent moment concrete: from here, a model writes. |
| Q6 | Name the server's admin on the trust card ("Deze server wordt beheerd door Anna.")? | **Yes**, by username. People trust a person they know more than an anonymous server, and the admin can technically reach the machine (U5 key files). Say who, not what they can do. |
| Q7 | Start the first sync automatically after the key is saved? | **Yes.** The second tap ("Eerste synchronisatie starten") has no purpose for a new user, and every minute counts for the first Vandaag. |
| Q8 | When the first sync completes, send a notification? | **Only if the person already turned notifications on** (they cannot have during onboarding: the opt-in is in context). Otherwise the Vandaag top slot line is enough. No new notification type. |
| Q9 | Does `/setup` (web) and the app's setup status page go away? | **Yes**: replaced by onboarding + the plain form, which is also Instellingen › Wat je gebruikt. One component, one set of words. |
| Q10 | Can the owner's existing account see the onboarding? | **Not automatically.** Existing users with a key get no onboarding; they get "Wat je gebruikt" in Instellingen and "Opnieuw kennismaken" there to try it. |

---

## 5. Mock

`mock-coach.html` shows, side by side at phone width (393 pt), with synthetic data (user Eva, admin Anna, Google
Gemini, sync 23 → 64 of 180 days):
1. Welkom; 2. Garmin: trust card; 3. Wat je gebruikt (Eten and Gewicht off, sync line running); 4. De coach: consent
with "Staat uit" and the sample card; 5. Vandaag during the first sync (check-in usable, reserved verdict area, four
tabs); 6. Later, asking the coach: an "Eten aanzetten" card; 7. Instellingen › Wat je gebruikt (= the plain form's
body).

Shots: `shots-coach/mock-coach-{390,1440,3440}-{light,dark}.png` (`node tools/screenshot.mjs`, file URL, exit 0 = no
horizontal overflow).
