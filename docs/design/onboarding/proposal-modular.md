# Onboarding proposal: modular, "pick what you want" (designer 2 of 3, 2026-12-05)

Angle: products outside fitness that let a new person switch features on or off and make setup feel good. Mock:
`mock-modular.html` (synthetic person "Sam", zaterdag 5 december 2026; the switches and chips work in a browser), shots in
`shots-modular/`. Brief: `brief.md`.

**In one paragraph.** Three short steps after the first login, all of them skippable: **Koppel je Garmin** (the slow first
sync starts right away and a small strip follows the person through the next steps), **Waar wil je mee beginnen?**
(optional goal chips that pre-set the switches), **Kies je functies** (four switches, and the app's real tab bar at the
bottom of the screen changes as you flip them). A fourth screen, the existing coach consent, appears only when the Coach
switch went on. Then the person lands on Vandaag, which is already useful while the sync runs: the check-in works
without Garmin data. Later, **Instellingen › Functies** shows the same rows with the same words, in the app and on the
web. Every switch saves on tap, so there is nothing to "finish" and nothing is lost when someone leaves halfway.

---

## Part 1: Research

I picked nine products and two pattern sources. For each: how toggling is shown, live preview, progress/skip/back,
motion, and what goes wrong. **Seen** means I read a primary page or a screen-level write-up; **described** means I only
read a third-party description and did not see the screens myself.

### 1.1 Notion: use-case picker with a live preview (described)
- **Toggling:** one question, "how will you use Notion" (work, personal life, school); the answer decides which
  templates and starter workflows you get
  ([Candu, Notion onboarding](https://candu.ai/blog/how-notion-crafts-a-personalized-onboarding-experience-6-lessons-to-guide-new-users);
  [Supademo gallery](https://supademo.com/user-flow-examples/notion)).
- **Live preview:** "a UI preview changed as you answered": you see your workspace take shape while you choose (Candu).
- **Progress/skip:** six steps (profile, team check, use case, preview, workspace name, tour). After you start, a
  checklist of next actions keeps going (Supademo).
- **Wrong:** fully filled templates overwhelm, and pre-filled properties make your own pages look unfinished
  (user reviews on [notion.com templates](https://www.notion.com/templates/product-design-rfc)). In 2026 Notion swapped
  the survey for an AI home (Candu): the survey was not essential.
- **Take:** the preview that changes while you choose. **Leave:** templates full of fake content.

### 1.2 Duolingo: goal first, value before the account (described)
- **Toggling:** a goal question and a "why are you learning" question with tappable options; then a level choice or a
  placement test ([Appcues GoodUX, Duolingo](https://goodux.appcues.com/blog/duolingo-user-onboarding)). Duolingo added
  goal-setting to sign-up because a streak needs a goal
  ([First Round Review, Gina Gotthilf](https://review.firstround.com/the-tenets-of-a-b-testing-from-duolingos-master-growth-hacker)).
- **Value first:** you do a lesson before you make an account; sign-up is optional and asked again after lessons.
- **Motion:** animated progress bar and a mascot, Duo.
- **Wrong:** a guilt-tripping mascot, streak pressure (our glossary bans streaks and praise or blame:
  `docs/design/glossary-nl.md` "Eten en dagdoel"). None of the sources give A/B numbers for the goal step.
- **Take:** get value in the first minute (for us: the check-in before Garmin data arrives). **Leave:** mascot, streaks.

### 1.3 Headspace: a short quiz that shapes what you see next (seen: case study with numbers)
- **Toggling:** multi-select "need states" plus experience; the answer picks a recommended course
  ([Irrational Labs, Headspace](https://irrationallabs.com/case-studies/headspace-doubled-course-starts/)).
- **Result:** course starts went from about 31 % to 63 % when the recommendation *felt* like a fit. But active
  meditation days did **not** change significantly. A quiz raises the first step, not the habit.
- **Wrong:** in the earlier flow the goal answer did not visibly change the content, and notifications were asked too
  early ([growth.design, Headspace](https://growth.design/case-studies/headspace-user-onboarding)).
- **Take:** the answer must visibly change something right away. Our goal chips say on the same screen which functions
  they switch on. **Leave:** promising personalisation that doesn't happen.

### 1.4 Superhuman: full-screen setup steps and practice on safe data (seen: First Round write-up with numbers)
- **Toggling:** feature opt-ins as full-screen steps; "Get Me To Zero" opt-in at 57 %.
- **Numbers:** completion of setup steps went from 30 % to over 98 % once they became full-screen steps, and opt-in to
  key features from 45 % to nearly 80 %. Practice runs in a synthetic inbox
  ([First Round, Superhuman onboarding playbook](https://review.firstround.com/superhuman-onboarding-playbook.md)).
- **Wrong:** mandatory 1:1 calls don't scale (attendance fell from 100 % to 15 % once they were optional).
- **Take:** one choice per full screen beats a settings page for first-time choices. A labelled synthetic preview is
  fine while the real data is still on its way.

### 1.5 Linear: one minute, no tour (described)
- Seven quick screens in about a minute, a light/dark theme choice early, the command menu taught before any work, then
  "a blinking cursor in your first issue". The bet is that "the product teaches itself"
  ([Candu, Linear teardown](https://www.candu.ai/blog/linear-onboarding-teardown);
  [Linear changelog 2019](https://linear.app/changelog/2019-05-09-first-time-user-experience)).
- **Wrong:** NN/g says a visual-theme choice "doesn't belong in onboarding" because people can't judge a design they
  haven't used ([NN/g, Mobile app onboarding](https://www.nngroup.com/articles/mobile-app-onboarding/)).
- **Take:** short, and the landing is the real product. **Leave:** cosmetic choices.

### 1.6 Raycast: switch built-in extensions on in setup (described)
- First launch: "Begin setup", switch built-in extensions on or off (Contacts and others), pick the hotkey; you can
  change extensions later in settings
  ([Raycast manual, Windows getting started](https://manual.raycast.com/windows/getting-started);
  [mvolkmann, Raycast](https://mvolkmann.github.io/blog/raycast)). The current Mac quickstart page doesn't describe that
  screen ([manual.raycast.com/quickstart](https://manual.raycast.com/quickstart.md)), so I haven't seen it.
- **Take:** a feature list with switches in the first run, and the same list in settings.

### 1.7 Arc (Arc Max): opt-in feature switches (described)
- AI features are opt-in under Settings › Arc Max, with more than one switch; organisations can turn them all off
  ([Arc help, group policies](https://resources.arc.net/hc/en-us/articles/22353769256471-How-To-Set-Arc-Group-Policies);
  [supasidebar, Arc AI features](https://supasidebar.com/blog/arc-browser-ai-features-2026)). Features were removed
  without notice (third-party claim).
- **Take:** features that send data to an outside model are opt-in, one switch each. That matches our coach consent
  (ADR 0021 §0).

### 1.8 Apple: HIG onboarding and the Health Checklist (seen: primary)
- HIG: "fast, fun, and optional"; "Teach through interactivity"; "Postpone nonessential setup flows or customization
  steps. Provide reasonable default settings"; a skipped tutorial "don't present it again", but make it "easy to find…
  in a help, account, or settings area"; ask for a permission in onboarding only when the app needs it to work
  ([HIG, Onboarding](https://developer.apple.com/design/human-interface-guidelines/onboarding)).
- Health Checklist: one list of health features, each showing whether it's on, "tap an item to turn it on or learn more";
  features you can't use are listed under "Unavailable" ([Apple, Use the Health app](https://support.apple.com/104997);
  [iDownloadBlog](https://www.idownloadblog.com/?p=833429), described).
- **Take:** the list *is* the settings page, so the first-run choices and later changes are the same screen. Show
  what's unavailable as a sentence, not as a greyed-out switch (our rule: "disabled controls are hidden",
  `docs/design/v4/system.md` §4).

### 1.9 Monzo Labs and bunq: feature switches inside the app (seen: primary help pages; community threads described)
- Monzo Labs: under your profile, a list of features in development, each with its own switch
  ([Monzo help, Labs](https://monzo.com/help/account-and-profile/labs-what-is);
  [Monzo blog 2018](https://monzo.com/blog/2018/04/27/introducing-monzo-labs/)).
- **Wrong:** in one case a Labs switch could not be turned back off after the feature moved to Settings › Theme, and
  a hidden pot could only come back in "legacy mode"
  ([Monzo community, high contrast](https://community.monzo.com/t/now-in-labs-high-contrast-themes/152056);
  [App evolution thread](https://community.monzo.com/t/app-evolution-now-in-monzo-labs/141702/1)). Lesson: anything you
  can hide needs one obvious way back. bunq puts its switches (notifications, hide balance, home folders) across
  several settings pages ([bunq help, Home tab](https://help.bunq.com/articles/home-tab)), so there is no single overview.
- **Take:** one page holds every switch, and it is the only place to turn things on and off.

### 1.10 Pattern sources
- **NN/g:** onboarding is justified when the app needs information or context; content customisation fits, visual
  customisation doesn't; deck-of-cards tutorials "didn't improve task performance"
  ([NN/g, Mobile app onboarding](https://www.nngroup.com/articles/mobile-app-onboarding/)). Progressive disclosure: at
  most two levels; a staged sequence works when the steps barely depend on each other
  ([NN/g, Progressive disclosure](https://www.nngroup.com/articles/progressive-disclosure/)).
- **growth.design:** ask for notifications "after users have their first Aha-moment"; list exactly what you will
  send instead of "relevant notifications"; remind people of the promised outcome during the first session
  ([5 onboarding mistakes](https://growth.design/case-studies/5-product-onboarding-mistakes-to-avoid/markdown)).

### 1.11 What this means for GarminCoach
1. Show a choice's effect right away (Notion preview, Headspace lesson). Our preview is the **real tab bar**, not a
   picture of a phone.
2. One question per full screen (Superhuman), at most three steps, every step skippable (HIG, NN/g).
3. Defaults decide the result for most people (HIG): defaults follow the goal, and anything that sends data out
   stays opt-in (Arc, ADR 0021).
4. The list from the first run is also the settings page (Health Checklist, Raycast), with one way back for anything
   hidden (Monzo's mistake).
5. Value before data (Duolingo): the check-in is useful in minute one.
6. No permission prompts, mascot, streaks, confetti or progress dots (growth.design; our anti-patterns).

---

## Part 2: The proposal

### 2.1 What exists today (verified in code)

| Fact | Where |
|---|---|
| There is no invite link. The admin creates a username + beginwachtwoord and passes it on; at first login the person must choose a password (`must_change_password` blocks everything else) | `frontend/lib/i18n/nl/admin.ts:24`; `docs/adr/0019-multi-user-data.md:69,76` |
| "Aan de slag" is a checklist, not a wizard; steps GARMIN_KEY, GOAL, MEALIE_SERVER (admin), MEALIE_TOKEN, CALENDAR, COACH_MODEL, COACH_ON (only once a model is linked); only the dismissal is stored | `backend/app/src/main/kotlin/dev/garmincoach/app/coach/ServerSetup.kt:57,80-91`; `frontend/lib/api.ts:2271-2278` |
| The web offers Aan de slag once after login; in the app it is a Vandaag prompt card and a Settings row | `frontend/components/auth/LoginForm.tsx:65`; `mobile/ui/.../screens/today/TodayScreen.kt:307`; `.../settings/SettingsScreen.kt:151-159` |
| D50 rejected a "generic onboarding stepper" (no stepper, no progress bar, no hero) | `docs/design/v4/decisions.md:634-636` |
| The coach is opt-in and off by default (`coach_profile.enabled`); turning it on is the consent; the words exist | `docs/adr/0021-week-planner-coach.md:35`; `frontend/lib/api.ts:1944,2210`; `frontend/lib/i18n/nl/week.ts:54-55,139-154` |
| Coach off: the Coach tab stays and says "De coach staat uit." + why to turn it on; the week plan falls back to rules; no daily note; food estimates refused | `frontend/components/chat/CoachChat.tsx:497-498`; `week.ts:49,135`; `docs/adr/0027-daily-coach-note.md:40`; `frontend/lib/i18n/nl/food.ts:329` |
| Tabs: Vandaag · Coach · Eten · Week · Verloop, fixed; there's no switch for Eten or Week | `mobile/ui/.../ui/App.kt:67-68`; `frontend/components/ui/AppShell.tsx:19-23` |
| Weight direction (LOSE/HOLD/GAIN, null = not chosen), pace, carb guide, weigh days, goal text are profile fields | `frontend/lib/api.ts:1946,1962-1968`; `food.ts:251-252` |
| Notifications: master `enabled` (default on), types workout/bodyCheck/garmin on, week off, weighIn derived from `weighCadence` (OFF unless LOSE/GAIN with a recent weigh-in) | `backend/core/.../notify/NotificationModels.kt:176-185`; `frontend/lib/api.ts:2645-2668` |
| The native app can't receive push yet (web push only) | `mobile/shared/.../i18n/NotifyDict.kt:36` |
| Garmin key and first sync can be done in the app (R32) | `mobile/shared/.../state/SettingsForms.kt:77-92,95` |
| Sync progress is already readable: per stream `oldestSyncedDate`, `backfillComplete`, `running` | `frontend/lib/api.ts:20-36` |
| Backfill goes newest first, 180 days (per-day streams 14) | `docs/adr/0001-architecture.md:88-90`; `backend/app/src/main/resources/application.yml:61-62` |
| "Je normaal" (28-day baseline) is valid from 14 days with a value; the 7-day one from 4 | `docs/adr/0004-daily-dashboard-and-readiness.md:28-29` |
| Settings root order: Aan de slag (while open) · Account · Coach · Meldingen · Koppelingen · Gegevens · Taal · Beheer · Feedback · Over | `SettingsScreen.kt:144-174`; `frontend/app/settings/page.tsx:14-35` |
| Glossary: never "onboarding" or "intake" in copy; "onderdeel" already means a food item | `docs/design/glossary-nl.md:170`, "Eten en dagdoel" table |

**Tension with D50.** D50 rejected a stepper because it looks generated. This proposal keeps D50's spirit: no dots,
no progress bar, no hero illustration, no welcome deck. It has three real choices, each saving on tap, and a plain
"2 van 3" caption. The owner now asks for "mooi interactief" and switchable functions. That needs a moment where the
choices are made, and Aan de slag stays the checklist for the connections (Agenda's, Mealie, model).

### 2.2 The flow (iPhone, iPad, web: same steps, same words)

```
first login ─► [0] Kies je eigen wachtwoord   (exists, mandatory, unchanged)
            ─► [1] Koppel je Garmin           key → first sync starts → strip appears           "1 van 3"
            ─► [2] Waar wil je mee beginnen?  goal chips (optional) → pre-set switches         "2 van 3"
            ─► [3] Kies je functies           4 switches, the live tab bar                      "3 van 3"
            ─► [3a] Coach aanzetten           only if Coach went on and a model is available    (no count)
            ─► Vandaag                        first-sync state; check-in works; Aan de slag card
```

- **When:** after the first login, while the server says the first run hasn't been seen (backend §2.8). Once only. It
  never shows to existing users (the owner): for them every function is on, so nothing disappears.
- **Back:** native back on every step after 1 (app: push navigation; web: a "Terug" text button + browser back). Going
  back never undoes a saved choice. It only shows it again.
- **Skip:** step 1 "Later koppelen" (Vandaag then shows the existing missing-key card), step 2 "Overslaan", step 3 has
  no skip (the defaults are already the answer; "Verder" is the only action), step 3a "Nu niet".
- **Leave halfway** (close the app, reload): everything chosen so far is saved; the next launch lands on Vandaag. The
  first run is marked seen as soon as step 1 is shown, so it never nags. Instellingen › "Uitleg opnieuw bekijken"
  replays steps 2-3 (HIG: easy to find later).
- **Presentation:** iPhone full-screen cover (no tab bar of its own, only the preview); iPad a 580 pt form sheet, as
  Settings; web a full page at `/welkom` in the 38rem settings column, two columns ≥ 1000 px (mock screen 7).
- **One ink button per screen** (D6): "Verder" / "Koppelen" / "Zet aan". Skips are text buttons.

### 2.3 The screens

**[1] Koppel je Garmin.** Lede, one deck sentence that promises the outcome (growth.design "promised land"), the key
field (existing `GarminKeyForm`, with the optional expiry date), "Waar vind ik mijn sleutel? Uitleg" (opens an
in-app page, never the browser). After **Koppelen**: result line "✓ Gekoppeld…", the first sync starts (existing
`GarminStore.firstSync`) and the **sync strip** appears:
- 26 week ticks (180 days ≈ 26 weeks), filling **from the right**, because the backfill is newest first (ADR 0001). Key
  "juni … nu"; the line "Garmin · 12 van 180 dagen binnen" in tabular numbers; one sub line that changes with the state
  (§2.6). The strip stays at the top of step 2 (compact, without the key) and moves onto Vandaag.
- No spinner, no percent, no looping motion. Each tick fills in 150 ms as a chunk lands; with Reduce Motion it just
  fills.

**[2] Waar wil je mee beginnen?** Six chips, multi-select, selected = ink fill + ✓ (system rule), 44 pt high, wrapping.
Afvallen and Aankomen exclude each other. Under the chips, a polite live line says the effect at once (Headspace
lesson): "Daarvoor zetten we aan: **Week · Eten · Gewicht**. De coach vragen we je apart."

| Chip | Pre-sets | Also writes (existing fields) |
|---|---|---|
| Fitter worden | Week | adds to `goalText` when it is empty |
| Beter herstellen | nothing extra (core) | `goalText` |
| Sterker worden | Week (Kracht appears by itself) | `goalText` |
| Afvallen / Aankomen | Eten + Gewicht | `weightDirection` LOSE / GAIN (the GOAL step is then done) |
| Mijn week plannen | Week | — |
| none chosen | core only | — |

The coach is never switched on by a chip: it needs consent.

**[3] Kies je functies** (the centrepiece; mock screen 3). A panel of rows, each: name (17/680), one line that is the
**current consequence** (on: what you get, `ink2`; off: "Uit: …" in `ink`, because the consequence is the news), and a
switch. The first row is "Vandaag en Verloop · Altijd aan" (text, no greyed-out switch). Footer: "Plekken die pijn doen,
Kracht en je dagboek verschijnen vanzelf zodra je ze gebruikt."
- **Live preview = the real chrome.** iPhone: the tab bar sits where it will be, with the caption "Zo wordt je
  tabbalk" and one line "Op Vandaag: advies · plan · Eten · Gewicht". iPad and web: the sidebar is the preview ("Zo
  wordt je menu"), and on the web a right-hand column shows a mini Vandaag with example figures (labelled "met
  voorbeeldcijfers"; Superhuman's safe sample data) whose rows appear and go with the switches.
- **Motion:** a tab that appears grows from zero width while its label fades in (220 ms `cubic-bezier(.2,.7,.2,1)`,
  neighbours reflow); one that goes shrinks the same way; switch = native toggle + selection haptic; the row's line
  crossfades 150 ms. **Reduce Motion:** no width animation, the tab just appears; the haptic stays.
- Each switch writes on tap (D21: commit per control); a failed write puts it back with "Niet opgeslagen. Opnieuw" in
  the panel footer.

**[3a] Coach aanzetten** (only when the Coach switch went on). The existing consent words verbatim (`optin.*`), plus one
new line: "Functies die uit staan gaan ook niet mee: Eten uit betekent dat de coach niets over je eten krijgt."
**Zet aan** writes `enabled=true` (the consent); **Nu niet** sets the switch back to off. With no model available on
the server, the Coach row in step 3 has **no switch**; its line reads "Kan nog niet: er is nog geen taalmodel ingesteld
op deze server." and 3a is never shown (HIG/Health Checklist "unavailable").

**Vandaag, first time** (mock screen 5). The normal Vandaag, honest about what is still on its way:
- Top line "Zaterdag 5 december · Ophalen…"; verdict area: "Je eerste advies komt eraan." / "Over een paar minuten."
  in the verdict styles (no skeleton blocks, no shimmer); the sync strip under it.
- **Even checken** works now (the compact card of ADR 0024 §4.3); answering saves and "telt mee in je advies" (Duolingo:
  value before data).
- The prompt slot keeps its priority order (missing key → check-in → …). Aan de slag ("3 van 5 ›") holds what is left:
  Agenda's, Mealie, the model. The setup steps are filtered by the chosen functions (§2.8).
- Tab bar = the chosen functions.

**Instellingen › Functies** (mock screen 6). A new root row **Functies** directly after
Account (value counts the four switches, for example "3 van 4 aan"). The page has the same rows and words as step 3, the same switch behaviour, no preview, a polite announcement
instead. Footer: "Meldingen die bij een functie horen gaan mee aan en uit. De rest regel je bij Meldingen ›". Below:
"Uitleg opnieuw bekijken ›". The Coach switch opens the existing consent sheet (on) or turns it off with the existing
`coach.offDone` line. Same page on the web (`/settings/functies`). Never "go to the web" (owner rule).

### 2.4 The switchable functions, defaults, and what "off" means

| Function | Default for a new user | Off means: tabs and screens | Off means: coach | Off means: notifications | Data |
|---|---|---|---|---|---|
| **Vandaag en Verloop** (advies, check-in, Verloop + Trainingen, Plekken, Kracht, Dagboek, Wat werkt) | always on | — | — | T1 Training, T3 Even checken, T4 Garmin-koppeling stay as set in Meldingen | synced |
| **Coach** (chat, daily note, coach weekplan, food estimate, photo estimate) | **off** (consent, ADR 0021 §0) | the Coach tab **stays** and shows the existing off state + "Coach aanzetten" (the one way back in place); "Vraag je coach" line on Vandaag hidden; Beschrijven/photo in the Eten add sheet hidden | nothing leaves the server; weekplan from rules (existing) | — | chat history kept |
| **Week** (week plan, fixed sessions, calendars, proposals) | **on** | Week tab hidden; Vandaag plan row + "Je week ›" hidden; Agenda's step leaves Aan de slag | no plan proposals, no Sunday draft | T5 Je week off | plans kept |
| **Eten** (food log, dagdoel, carb guide, Mealie meals, fixed meals) | **off**, on with Afvallen/Aankomen | Eten tab and the toolbar `+` hidden; Vandaag Eten readout hidden; meal slots leave the week plan; Mealie step leaves Aan de slag | gets no food data, never brings up food | — | Garmin's own nutrition totals still synced; logged food kept |
| **Gewicht** (Gewicht readout + page, streefgewicht, weigh plan) | **off**, on with Afvallen/Aankomen | Vandaag Gewicht readout hidden; no door to the Gewicht page (the weight card on the Presteren page stays, ADR 0024 §2); GOAL step leaves Aan de slag unless Eten is on | no weight talk | T2 Weegmoment off (`weighCadence` OFF) | weigh-ins from Garmin still synced |

Why these four and not more: they are the four areas that cost the person effort or attention every day (talking,
planning, logging food, weighing). Plekken, Kracht and Dagboek cost nothing until used: they appear only when there is
something to show, so a switch would only add a decision. Should the check-in be a switch? No: it is the USP
(mission §USP 2) and skipping it costs nothing.

**Gewicht without Eten** is allowed (watching weight without logging food). **Eten without Gewicht** is allowed: the
dagdoel works on "houden" (direction null is computed as HOLD, `frontend/lib/api.ts:1964`).

### 2.5 Interactions and motion (summary)

| Moment | Motion (Reduce Motion) | Haptic |
|---|---|---|
| Step change | native push (app); web: none, focus moves to the new h1 | — |
| Chip tap | fill, no scale (same) | selection |
| Effect line under chips | crossfade 150 ms (cut) | — |
| Switch | native toggle; row line crossfade 150 ms (cut) | selection |
| Tab/sidebar item appears or goes | width/height 220 ms + label fade 160 ms (instant) | — |
| Sync tick lands | 150 ms fill (instant) | — |
| Sync done | the strip says "Alles binnen" once, and leaves Vandaag on the next open | success once |
| Save fails | switch/chip reverts + "Niet opgeslagen. Opnieuw" | error |

Never: confetti, a mascot, looping or breathing indicators, progress dots, a celebration screen
(`docs/design/v4/system.md` §7).

### 2.6 The first sync still running (and a user with no history)

| State (from `GET /api/sync/status`) | Strip line | Sub line |
|---|---|---|
| running, nothing in yet | Garmin · 0 van 180 dagen binnen | Je nieuwste dagen eerst, dus je eerste advies staat er over een paar minuten. |
| running, < 14 days with values | Garmin · 7 van 180 dagen binnen | Voor je normaal zijn 14 dagen nodig, er zijn er 7. Intussen telt hoe jij je voelt al mee. |
| running, ≥ 14 days | Garmin · 98 van 180 dagen binnen | Je normaal is bekend. De rest is voor Verloop. |
| done, full history | Alles binnen: 180 dagen. | (strip leaves Vandaag on the next open) |
| done, short history (new watch: `oldestSyncedDate` recent, backfill complete) | Alles binnen: 9 dagen. | Garmin heeft nog niet meer van je. Je normaal kennen we over 5 dagen. |
| failed / key rejected | Ophalen lukte niet. | the existing key/sync error words + Opnieuw (T4 rules unchanged) |

"Van 180" comes from the server, not hard-coded (backend §2.8). Days are counted as "dagen", never "nachten"
(glossary D81). The verdict area never shows a fake verdict; readiness keeps its existing "Nog geen gereedheid:
daarvoor is je normaal nog niet bekend." (`frontend/lib/i18n/nl/status.ts:373`).

### 2.7 Accessibility

- **VoiceOver / screen readers.** Switch = `role="switch"` (web: `<button role="switch" aria-checked>`; Compose
  `Role.Switch` + `toggleableState`), label = function name, description = the current line. The preview tab bar is
  hidden from assistive tech, because a second, fake tab bar would be read as navigation. Instead a polite live region
  says the effect: "Eten aan. Er komt een tab Eten bij." / "Week uit. De tab Week verdwijnt." Chips = `aria-pressed`
  toggle buttons in a labelled group; the effect line is polite. Order: step caption → title → deck → rows → footer →
  Verder → skip. Focus goes to the title on each step. The sync strip is one status element whose label is the line
  (the ticks are hidden).
- **Dynamic Type to AX5.** Rows: the switch drops under the text (the GcToggleRow rule of
  `docs/design/v4/notifications.md` §2 "Large text"); chips wrap one per line if needed; the tab bar preview becomes a
  sentence ("Je tabbladen: Vandaag, Coach, Week, Verloop") because five icons with labels won't fit; the sync strip
  keeps its ticks (decorative) and the line wraps. Nothing truncates. Bold Text and Increase Contrast use the IC
  tokens.
- **Web 320 px.** One column, no horizontal scroll (mock checked at 320, 360 and 1440: tool exit 0); tab labels at
  10 px fit at 320 px. Keyboard: Tab through, Space toggles, Enter on Verder; focus ring 2 px ink, offset 2.
- **Contrast.** Only token pairs from `system.md` §2.3: ink on surface/bg ≥ 15.5, ink2 ≥ 7.2, ink3 ≥ 5.07, the switch
  outline `edge` on `surface` 3.94 / 4.83 (≥ 3 for UI components), the selected chip `surface` on `ink` 18.5 / 15.6.
  No metric hue in the flow except the example Herstel mark in the web preview (on `surface`).

### 2.8 What it asks of the backend (high level, for the architect's ADR)

1. **Per-user function choices**: Week, Eten, Gewicht as on/off, stored per user (RLS, ADR 0019), read by both
   clients **before the shell draws its tabs** (with the session or the setup read), written per switch. The Coach
   keeps its existing `coach_profile.enabled`. Migration: every existing user gets all three on.
2. **First-run state**: "first run seen at" per user, separate from `setupDismissedAt` (dismissing the checklist is
   not the same as having seen the flow).
3. **The server respects the choices** (the clients only hide things):
   - notifications: Week off → T5 off; Gewicht off → T2 off. T1, T3, T4 unaffected;
   - coach: the summary it receives, its opening turn, the daily note and the check-in turn leave out functions that
     are off (food, weight, week plan);
   - week planner: no meal slots with Eten off; no plan proposals with Week off;
   - setup checklist: steps filtered (GOAL only with Eten or Gewicht; MEALIE_* only with Eten; CALENDAR only with Week).
4. **Nothing is deleted** when a function goes off; sync is unchanged (all streams, always), so turning something on
   later shows the full history at once.
5. **Sync progress**: the existing status is enough; add the backfill target (`backfill-days`) to the status so the
   clients don't hard-code 180.
6. **Goal chips** write existing fields only (`goalText` when empty, `weightDirection`). The architect should confirm
   which pace a LOSE/GAIN direction gets when it is set without a pace.

No new Garmin calls, no write to Garmin, no change to the key path (ADR 0002).

### 2.9 Draft Dutch words (both clients, verbatim)

| Screen | Key (proposed) | NL |
|---|---|---|
| 1 | welcome.garmin.title | Koppel je Garmin |
| 1 | welcome.garmin.lede | Elke ochtend vertellen we je of je vandaag hard kunt trainen of het rustig aan doet. Daarvoor lezen we je Garmin-gegevens. We schrijven niets naar Garmin. |
| 1 | welcome.garmin.save | Koppelen |
| 1 | welcome.garmin.later | Later koppelen |
| 1 | welcome.garmin.help | Waar vind ik mijn sleutel? |
| 1 | welcome.garmin.saved | Gekoppeld. We halen nu je gegevens op, dat loopt door terwijl jij verder gaat. |
| all | welcome.step | {n} van {total} |
| all | welcome.next | Verder |
| strip | sync.strip.line | Garmin · {n} van {total} dagen binnen |
| strip | sync.strip.first | Je nieuwste dagen eerst, dus je eerste advies staat er over een paar minuten. |
| strip | sync.strip.normalWait | Voor je normaal zijn 14 dagen nodig, er zijn er {n}. Intussen telt hoe jij je voelt al mee. |
| strip | sync.strip.normalKnown | Je normaal is bekend. De rest is voor Verloop. |
| strip | sync.strip.done | Alles binnen: {n} dagen. |
| strip | sync.strip.short | Garmin heeft nog niet meer van je. Je normaal kennen we over {n} dagen. |
| strip | sync.strip.failed | Ophalen lukte niet. |
| 2 | welcome.goal.title | Waar wil je mee beginnen? |
| 2 | welcome.goal.lede | Kies wat bij je past, meer mag. Je kunt het altijd aanpassen. |
| 2 | welcome.goal.fitter / herstel / sterker / af / aan / week | Fitter worden / Beter herstellen / Sterker worden / Afvallen / Aankomen / Mijn week plannen |
| 2 | welcome.goal.effect | Daarvoor zetten we aan: {functions}. De coach vragen we je apart. |
| 2 | welcome.goal.effectCore | Daarvoor is Vandaag en Verloop genoeg. In de volgende stap kun je meer aanzetten. |
| 2 | welcome.goal.none | Niets gekozen: je begint met Vandaag en Verloop. In de volgende stap kun je meer aanzetten. |
| 2 | welcome.skip | Overslaan |
| 3 | functions.title | Kies je functies (first run) / Functies (Instellingen) |
| 3 | functions.lede | Wat uit staat, verdwijnt uit beeld. Je Garmin-gegevens halen we toch op, dus later aanzetten kan altijd, met je hele geschiedenis. |
| 3 | functions.core / .core.line | Vandaag en Verloop / Je advies voor vandaag, even checken, je trainingen en hoe je herstelt. |
| 3 | functions.always | Altijd aan |
| 3 | functions.coach.on | Een gesprek met je coach, een notitie bij je dag en hulp bij je weekplan. |
| 3 | functions.coach.off | Uit: er gaat niets naar buiten. De tab Coach blijft, om hem aan te zetten. |
| 3 | functions.coach.unavailable | Kan nog niet: er is nog geen taalmodel ingesteld op deze server. |
| 3 | functions.week.on / .off | Een plan voor je week rond je vaste trainingen en je vrije tijd. / Uit: geen tab Week, geen plan op Vandaag en geen melding op zondag. |
| 3 | functions.food.on / .off | Bijhouden wat je eet, met een dagdoel dat meebeweegt met je training. / Uit: geen tab Eten en geen +. Wat je al bijhield blijft bewaard. |
| 3 | functions.weight.on / .off | Je gewicht op Vandaag, een streefgewicht en een weegmoment als je dat wilt. / Uit: geen gewicht op Vandaag en geen weegmoment. |
| 3 | functions.foot | Plekken die pijn doen, Kracht en je dagboek verschijnen vanzelf zodra je ze gebruikt. |
| 3 | functions.preview.tabs / .menu | Zo wordt je tabbalk / Zo wordt je menu |
| 3 | functions.preview.today | Op Vandaag: {parts} |
| 3 | functions.preview.sentence (AX) | Je tabbladen: {tabs} |
| 3 | functions.announce.on / .off | {name} aan. Er komt een tab {tab} bij. / {name} uit. De tab {tab} verdwijnt. |
| 3a | (existing) optin.title, optin.lead, optin.sendsLabel, optin.sends, optin.neverLabel, optin.never, optin.off, optin.confirm | unchanged (`week.ts:54-55,139-144`) |
| 3a | optin.functionsOff | Functies die uit staan gaan ook niet mee: Eten uit betekent dat de coach niets over je eten krijgt. |
| 3a | optin.notNow | Nu niet |
| Vandaag | today.firstVerdict / .firstDeck | Je eerste advies komt eraan. / Over een paar minuten. |
| Settings | settings.functions / .value | Functies / {n} van {total} aan |
| Settings | functions.settings.lede | Wat uit staat, verdwijnt uit beeld. Je gegevens blijven bewaard, dus aanzetten kan altijd. |
| Settings | functions.settings.notify | Meldingen die bij een functie horen gaan mee aan en uit. De rest regel je bij Meldingen › |
| Settings | welcome.replay | Uitleg opnieuw bekijken |

Checked against the glossary: "functies" (the owner's own word; "onderdelen" is taken by food items), "bijhouden"
(never "loggen"), "dagdoel", "weegmoment", "melding", "taalmodel" only where it explains why, "de coach / hem", no
"onboarding", "intake", "AI", no exclamation marks.

### 2.10 Open questions for the owner (each with a recommendation)

1. **Does "off" hide the tab, or only quiet it?** *Recommend: hide* the Week and Eten tabs (that is what "uitzetten"
   means to a person), with Instellingen › Functies as the one way back.
2. **Can the Coach tab be hidden?** *Recommend: no.* It is "the heart" (ADR 0024 §4.2) and its off state is the one place
   to switch it on. Hiding it removes the way back.
3. **Defaults for Eten and Gewicht for a new user?** *Recommend: off, unless the goal is Afvallen or Aankomen.* Logging
   food is daily work; asking for it uninvited is the "nudging too hard" mistake.
4. **Do existing users (you) see the flow?** *Recommend: no.* Everything stays on; you get the Functies row in
   Instellingen.
5. **Notifications in the flow?** *Recommend: no.* On the web, offer them after the first workout comes in (prompt
   slot, "Wil je een melding als een training binnenkomt?"). The app shows nothing until it can receive push
   (`NotifyDict.kt:36`).
6. **An invite link instead of username + beginwachtwoord?** *Recommend: not now.* The flow starts at first login, which
   works today. A link is a separate ADR (ADR 0018/0019) if you want it.
7. **May someone skip the Garmin key?** *Recommend: yes* ("Later koppelen", for example while waiting for Garmin's
   approval of the key). Vandaag's missing-key card then takes over.
8. **Should the check-in be a switch?** *Recommend: no.* It is the USP and costs nothing when skipped.
9. **What should the goal chips write?** *Recommend: `goalText` (only when empty) and the weight direction*, so the coach
   knows the goal without asking again.

### 2.11 Anti-patterns checked

Removed or avoided (`agent-os/standards/frontend/design-anti-patterns.md`, v4 §11): no stepper dots or progress bar,
no hero or illustration, no mascot or emoji, no "AI" framing, no pre-picked answers in a check-in (switch defaults are
stated settings, not fake data), no greyed-out disabled switch (a sentence instead), no centred empty state (the
first-run Vandaag says what arrives when), no loading shimmer, no green "OK" box (the result line is ink text), one
ink button per screen, one-colour wordmark.

Proposed new entries (verbatim):
- "A feature picker whose preview is a picture of a phone, a second fake tab bar inside the screen. It is the stock
  onboarding illustration, and screen readers read it as navigation. Let the real chrome (tab bar, sidebar) be the
  preview, and announce the change."
- "A personalisation question whose answer changes nothing visible. It is the survey template, and people learn to
  ignore questions. Show the effect on the same screen."
- "A switch that hides something with no way back from where it was (Monzo's hidden pots). Every hide has one
  obvious place to undo it, named in the 'off' line."
