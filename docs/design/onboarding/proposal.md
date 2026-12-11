# Onboarding for new users: the one proposal (lead designer, 2026-12-05)

- Status: **proposal for the owner**. Merges `proposal-fitness.md`, `proposal-modular.md` and `proposal-coach.md`
  (brief: `brief.md`). Owner page (Dutch, interactive): `voorstel.html`, shots in `shots-final/`.
- No production code, ADR, REST contract or schema is changed by this document. Synthetic data only.

**In one paragraph.** After the first login and the new password, a short **Welkom** and three counted steps:
**Koppel je Garmin** (four plain facts about the key, the key field; the first sync starts at once and a week strip
follows the person), **Wat wil je gebruiken?** (three switches, Weekplan, Eten, Gewicht, with defaults that come from
the person's own Garmin history and say why; the tab bar at the bottom is the live preview), **De coach** (the existing
consent, now with a "Staat uit" line that follows the switches; off unless the person says yes). Then the person lands
on a real Vandaag that already works during the first sync (check-in, honest counts), or, with the coach on, on the
Coach tab where the coach starts *kennismaken* while the data comes in. Afterwards the same rows live in
**Instellingen › Functies**, in the app and on the web. "Uit" hides and silences; it never deletes data and never stops
the sync.

**Without a Garmin** (owner, 2026-12-05: also design for people who may not have a Garmin): step 1 first asks
"Heb je een Garmin?" (Ja / Nee). "Nee" gets one honest screen of what works without a Garmin and what does not, then
the same steps 2 and 3. Vandaag then leads with Even checken and never shows a readiness verdict or a made-up score.
Gewicht is shown as "kan nog niet zonder Garmin" instead of a switch. Connecting a Garmin later has one place,
Instellingen › Koppelingen › Garmin, and the history then arrives as for anyone else. Details and the three-way split
of what the product needs: §14.

---

## 1. Facts this rests on (checked in the code myself)

| Fact | Where |
|---|---|
| No invite link: the admin creates a user with a *beginwachtwoord*; at first login the person picks a password | `frontend/lib/i18n/nl/admin.ts:24`; `frontend/components/auth/LoginForm.tsx:39, 61-73` |
| The web offers today's checklist once after login (`/setup`, "Aan de slag") | `LoginForm.tsx:65-66`; steps `backend/app/.../coach/ServerSetup.kt:57`, derived `:77-91`; only the dismissal is stored (`setupDismissedAt`, `backend/core/.../planner/CoachProfile.kt:45`) |
| Coach is opt-in, off by default | `CoachProfile.kt:26` (`enabled = false`); consent words `frontend/lib/i18n/nl/week.ts:54-55, 139-144` |
| Tabs are fixed today: Vandaag · Coach · Eten · Week · Verloop | app `mobile/ui/src/commonMain/kotlin/dev/garmincoach/mobile/ui/App.kt:67-68`; web `frontend/components/ui/AppShell.tsx:18-24` |
| Weight direction (null = not chosen, computed as HOLD) is an existing profile field; also today's GOAL setup step | `CoachProfile.kt:43`; `ServerSetup.kt:83` |
| Backfill: 180 days, newest first; Garmin food log per day for 120 days; weight a year | `backend/app/src/main/resources/application.yml:61-62`; `backend/core/.../sync/SyncStream.kt:24, 26`; `docs/adr/0001-architecture.md:88` |
| Weigh-in "recent" = a Garmin weigh-in in the last 90 days (precedent for the Gewicht default) | `backend/core/.../notify/NotificationModels.kt:152` |
| Notifications default on; workout, body check, Garmin on, week off | `NotificationModels.kt:178-184` |
| The native app cannot receive push yet | `mobile/shared/.../i18n/NotifyDict.kt:36` |
| Kracht shows on Vandaag only when strength advice is open (costs nothing without strength data) | `frontend/components/status/TodayView.tsx:108` |
| Existing words for the learning period and the pending verdict | `frontend/lib/i18n/nl/status.ts:151-152` ("Je advies komt met je slaap"), `:162-166` ("Wat we al kennen", "{n} van {m} dagen"), `:373` |
| Chat rules: no fake first coach message; the client cannot speak for the model | `docs/design/v4/decisions.md:515-523` (D41) |
| Consent = "Gaat mee" / "Nooit" before one "Zet aan" | `decisions.md:525-531` (D42) |
| A generic onboarding stepper was rejected (no stepper, progress bar, hero) | `decisions.md:634-636` (D50) |
| One selection grammar; setting toggles (`GcToggleRow`, web `.nf-switch`) are separate from segmented controls | `decisions.md:966-995` (D72); `frontend/components/notify/notify.css:17-25` |

---

## 2. The flow, step by step (iPhone, iPad, web: same steps, same words)

```
first login ─► [0] Kies je eigen wachtwoord      exists, server-enforced, unchanged
            ─► Welkom                            no count; what happens, three lines
            ─► [1] Heb je een Garmin?           "Stap 1 van 3"  Ja → key → first sync starts → week strip appears
                                                                Nee → "Zonder Garmin" screen (§14) → step 2
            ─► [2] Wat wil je gebruiken?        "Stap 2 van 3"  3 switches, smart defaults with a reason, live tab bar
            ─► [3] De coach                     "Stap 3 van 3"  consent (Zet aan / Zonder coach verder) or Later
            ─► Vandaag  (coach off)  or  Coach tab, kennismaken  (coach on)
```

| Step | Shows | Asks | Primary | Quiet way out |
|---|---|---|---|---|
| 0 | Existing password page | password | Opslaan | — (server gate) |
| **Welkom** | One sentence of what GarminCoach does; the three steps as a short list (Garmin koppelen · Kiezen wat je gebruikt · De coach, als je wilt); "Een paar minuten. Alles kun je later aanpassen." | nothing | Beginnen | Later (→ Vandaag, "Aan de slag" stays) |
| **1 Garmin** | First "Heb je een Garmin?" as a two-option answer track (Ja / Nee), nothing pre-picked. **Ja**: four facts as label/value rows (D42 form), then the key field and the optional expiry date; "Hoe maak ik een sleutel?" disclosure (existing hint). **Nee**: what works and what does not without a Garmin (§14), and where to connect one later | Ja/Nee, then the key | Ja: Koppelen → after success: Verder. Nee: Verder zonder Garmin | Ja: Later koppelen |
| **2 Functies** | Week strip on top; "Altijd aan" line; three switch rows (name, consequence line, switch); weight question under Eten/Gewicht when one is on; the tab bar at the bottom changes | switches, optional direction | Verder | — (the defaults are an answer) |
| **3 De coach** | Model available: the existing consent with a new "Staat uit" row. No model: one sentence + the existing model form | consent | Zet aan → after: Kennismaken | Zonder coach verder / Later |

- **Progress** is a text caption, "Stap 2 van 3 · Functies", part of the heading's spoken label. No dots, no bar, no cairn,
  no hero: D50's reason (the stepper is the generated look) still holds; three real choices with a caption do not need
  more.
- **Back**: native back (app push navigation; web "Terug" + browser back). Going back never undoes a saved choice.
- **Saving**: every switch writes on tap (commit per control, as Meldingen). Leaving halfway loses nothing; the next
  launch lands on Vandaag and "Aan de slag" lists what is still open. Progress is per user on the server, so app and web
  resume at the same step.
- **Presentation**: iPhone full-screen cover; iPad the same cover, two columns at ≥ 900 pt; web `/welkom` in the 38rem
  settings column, two columns at ≥ 900 px (§5). It replaces the after-login `/setup` offer (§8).
- **Garmin key success**: `PUT /api/garmin/key`, then `POST /api/sync` without a second tap (today a separate "Eerste
  synchronisatie starten"). The result line appears in place of the hint, the Primary becomes "Verder". No auto-advance:
  it would move VoiceOver focus under the person.
- **End**: no "Je bent klaar" page and no confetti. Coach off: "Naar Vandaag" on step 3 ("Zonder coach verder" lands
  there). Coach on: after "Zet aan" the result line "De coach staat aan." and the Primary "Kennismaken" opens the Coach
  tab; the model writes the first message there (existing R37 opening), quiet "Naar Vandaag" beside it.

---

## 3. The functions: defaults and what "Uit" means

Always on, not switches: **Vandaag** (advice), **Even checken**, **Pijn en stijfheid**, **Verloop** (Trainingen,
Kracht, Dagboek, Wat werkt). The screen says so in one line.

| Functie | Default for a new user | Without a Garmin (§14) | Uit: tabs and screens | Uit: the coach | Uit: notifications | Data |
|---|---|---|---|---|---|---|
| **Weekplan** | **Aan** (works without the coach: plan from fixed sessions) | **Aan**; the plan holds your fixed sessions only (no history to add usual sessions), you tick them done yourself | Week tab hidden; no "Gepland" row or draft door on Vandaag; Agenda's leaves "Aan de slag" | no plan proposals, no Sunday draft, no week tools | "Je week" off | plans and fixed sessions kept |
| **Eten** | **Smart, else Uit**: Aan when Garmin has food logged on ≥ 7 of the last 28 days, with the reason "Aan, want je hield in Garmin op 19 van de 28 dagen eten bij." | **Uit**; when on: logging works, **no dagdoel** (it needs Garmin's expenditure, or 14 logged days plus a weight, and weight only comes from Garmin today); the row says so | Eten tab and the `+` hidden; Eten readout gone from Vandaag; meal slots and Mealie leave the week plan and "Aan de slag" | gets no food context, no food cards or estimates | — | Garmin food keeps syncing; your entries kept |
| **Gewicht** | **Smart, else Uit**: Aan when Garmin has a weigh-in in the last 90 days: "Aan, want we zien 11 weegmomenten in 90 dagen." | **Not available**: a sentence instead of a switch ("Kan nog niet zonder Garmin: je gewicht komt nu alleen uit Garmin.") until manual weight exists (§14.4) | Gewicht readout and page door hidden | no weight talk, weight leaves its context | "Weegmoment" off | weight keeps syncing |
| ↳ *Wat wil je met je gewicht?* | shown when Eten or Gewicht is on; **unanswered** (Afvallen · Houden · Aankomen), optional | shown when Eten is on | — | — | the weigh-in suggestion follows the direction (existing rule) | existing profile field |
| **De coach** | **Uit** (legal default; on only through the consent) | **Uit**, same consent; he knows your profile, check-ins, spots, plan and logged food, not your recovery or trainings | Coach tab **stays**, with the existing off state and "Coach aanzetten"; no daily note; no Beschrijven/photo in Eten | nothing leaves the server | — | chat history kept |

Rules behind the table:
- **Uit hides and silences. It never deletes and never stops the sync.** Turning a function on later shows its history
  at once. Each "Uit" line names the price on the row itself ("Uit: geen tab Eten en geen +. Wat je bijhield blijft
  bewaard.").
- **Smart defaults say why**, under the name. The default is fixed once, when the person first opens step 2. Positive
  evidence is known early (newest first: the first weigh-in or food days arrive within the first chunks), "none" only
  once the whole window (90 / 28 days) is in. While the sync has not reached the window yet: "We kijken nog in je
  Garmin." and the row starts Uit. **A switch never moves by itself**: when the evidence arrives while the person is on
  the screen, only the line changes ("We zien nu 11 weegmomenten. Zet hem aan als je wilt."). Without a key: "Nog geen
  Garmin gekoppeld."
- **No greyed rows** (v4 §4): an off function is a row with its "Uit" line in ink.
- **Gewicht without Eten** and **Eten without Gewicht** are both allowed (direction null = HOLD for the dagdoel).
- **Existing users** (the owner) get all functions on and never see the flow.

Why these three switches and not more: they are the functions that cost the person daily attention (planning,
logging food, weighing). Even checken is the USP and free to skip; Pijn en stijfheid feeds safety guardrails and only
appears when a spot is reported; Kracht only appears with strength data. A switch for those would add a decision and
remove nothing anyone sees.

---

## 4. Each screen: interactions and Dutch words

Words follow `docs/design/glossary-nl.md`: je, sentence case, no exclamation marks, never "onboarding", "intake", "AI",
"module", "feature". New glossary entry proposed: **functie / functies** = a part of the app you can switch on or off
(the owner's own word; "onderdeel" is taken by food items).

### Welkom
| Key | NL |
|---|---|
| welcome.title | Welkom bij GarminCoach |
| welcome.lede | Elke ochtend in één zin wat je lijf vandaag aankan, en waarom. |
| welcome.steps | Je Garmin koppelen, als je er een hebt · Kiezen wat je gebruikt · De coach, als je wilt |
| welcome.time | Een paar minuten. Alles kun je later aanpassen in Instellingen. |
| welcome.start / welcome.later | Beginnen / Later |

### 1 Koppel je Garmin
| Key | NL |
|---|---|
| garmin.caption | Stap 1 van 3 · Garmin |
| garmin.title | Heb je een Garmin? |
| garmin.ask.yes / .no | Ja / Nee |
| garmin.ask.lede | Je slaap, herstel en trainingen komen uit Garmin Connect. Zonder Garmin werkt een deel van de app; je ziet zo welk deel. |
| garmin.lede (after Ja) | Koppel je Garmin. Daarvoor is je eigen sleutel nodig. |
| (after Nee) | the "Zonder Garmin" words of §14.3 |
| garmin.fact.read | **Alleen lezen** · We halen je gegevens op. We zetten nooit iets in Garmin. |
| garmin.fact.own | **Alleen van jou** · Je sleutel en je gegevens horen bij jouw account. Anderen op deze server zien ze niet. |
| garmin.fact.hidden | **Daarna onzichtbaar** · Na het opslaan tonen we de sleutel niet meer, ook niet aan jou. Hij gaat nooit naar de coach. |
| garmin.fact.revoke | **Altijd in te trekken** · Verwijder hem in Instellingen › Koppelingen of in Garmin Connect. |
| (existing) key label / expiry | Garmin Personal API-sleutel / Verloopdatum (optioneel) |
| garmin.how | Hoe maak ik een sleutel? (opens the existing three-line hint in place) |
| garmin.connect / garmin.next / garmin.later | Koppelen / Verder / Later koppelen |
| garmin.ok | Gekoppeld. We halen je gegevens op, de nieuwste eerst. Dat loopt door terwijl jij verder gaat. |
| (existing) invalid / expired | the existing key error words, under the field |

Interaction: paste is the normal path; the field masks after paste. Failure: existing words under the field, focus to
the field, error haptic. Success: success haptic once, result line, the week strip appears.
"Versleuteld" is deliberately not claimed (the per-user key is a file on the server, ADR 0019 U5).

### The week strip (steps 2–3 and Vandaag during the first sync)
26 small ticks (180 days ≈ 26 weeks) that fill **from the right**, because the backfill is newest first; under it one
line in tabular numbers and one sub line. Each tick fills in 150 ms as a chunk lands (Reduce Motion: it just fills).
No spinner, no percentage, nothing loops. The ticks are hidden from screen readers; the strip is one status element
whose label is the line, announced politely only at "je normaal is bekend" and "alles binnen".

| State (from `GET /api/sync/status`) | Line | Sub line |
|---|---|---|
| running, nothing in | Ophalen · 0 van 180 dagen | Je nieuwste dagen eerst, dus je eerste advies staat er over een paar minuten. |
| running, < 14 days | Ophalen · 7 van 180 dagen | Voor je normaal zijn 14 dagen nodig, er zijn er 7. Hoe jij je voelt telt al mee. |
| running, ≥ 14 days | Ophalen · 98 van 180 dagen | Je normaal is bekend. De rest is voor Verloop. |
| done | Alles binnen · 180 dagen | (strip leaves Vandaag on the next open) |
| done, short history (new watch) | Alles binnen · 9 dagen | Garmin heeft nog niet meer van je. Je normaal kennen we over 5 dagen. |
| failed | Ophalen lukte niet. | existing sync/key error words + "Nu ophalen" |
| no key ("Ja, later koppelen") | Nog geen Garmin gekoppeld · Koppelen › | — |
| no Garmin ("Nee") | (no strip at all) | — |

"Van 180" comes from the server, never hard-coded.

### 2 Wat wil je gebruiken?
| Key | NL |
|---|---|
| fn.caption | Stap 2 van 3 · Functies |
| fn.title | Wat wil je gebruiken? |
| fn.lede | Wat uit staat, zie je niet en hoor je niet van de coach. We halen alles wel op, dus later aanzetten werkt meteen. |
| fn.always | Altijd aan: je advies, even checken, pijn en stijfheid, en Verloop met je trainingen. |
| fn.week / .on / .off | Weekplan / Een plan voor je week, rond je vaste trainingen. Werkt ook zonder coach. / Uit: geen tab Week en geen plan op Vandaag. |
| fn.food / .on / .off | Eten / Bijhouden wat je eet, met een dagdoel uit je verbruik in Garmin. / Uit: geen tab Eten en geen +. Wat je bijhield blijft bewaard. |
| fn.food.why / .whyNone | Aan, want je hield in Garmin op {n} van de 28 dagen eten bij. / We zien geen eten in je Garmin. |
| fn.weight / .on / .off | Gewicht / Je gewicht uit Garmin op Vandaag, met je weegdagen. / Uit: geen gewicht op Vandaag en geen weegmoment. |
| fn.weight.why / .whyNone | Aan, want we zien {n} weegmomenten in 90 dagen. / We zien nog geen gewicht in je Garmin. |
| fn.wait | We kijken nog in je Garmin. |
| fn.found | We zien nu {n} {weegmomenten / dagen met eten}. Zet hem aan als je wilt. |
| fn.dir.title | Wat wil je met je gewicht? |
| fn.dir.choices / .later | Afvallen · Houden · Aankomen / Mag later. |
| fn.tabs (phone caption) | Zo wordt je tabbalk |
| fn.today | Op Vandaag: {parts} |
| fn.announce.on / .off | {Functie} aan. Er komt een tab {tab} bij. / {Functie} uit. De tab {tab} verdwijnt. |
| fn.next | Verder |

Interaction:
- **Row anatomy**: one ruled list on a panel (not a card per row): name 600, the current consequence under it (on:
  what you get in `ink2`; off: "Uit: …" in `ink`), the reason line in `ink3` 15 pt, the toggle at the end (the existing
  `.nf-switch` / `GcToggleRow`, 48 × 28). At large text the switch drops under the text.
- **Live preview = the real chrome.** iPhone: the tab bar is drawn where it will be, captioned "Zo wordt je tabbalk",
  with one line "Op Vandaag: advies · plan · gewicht". A tab that appears grows from zero width while its label fades in
  (220 ms `cubic-bezier(.2,.7,.2,1)`), one that goes shrinks the same way. Wide: the real sidebar plus a live Vandaag
  column (§5). Reduce Motion: no width animation, the tab just appears or goes.
- **Toggle**: 150 ms, selection haptic; the consequence line crossfades 150 ms in a reserved height (nothing below moves).
- **Direction track**: the D72 answer track (knob + ✓), nothing pre-picked; one tap saves.
- **Save fails**: the switch returns, "Niet opgeslagen · Opnieuw" under the list, error haptic.

### 3 De coach
| Key | NL |
|---|---|
| coach.caption | Stap 3 van 3 · De coach |
| (existing) optin.title, optin.lead, optin.sendsLabel/sends, optin.neverLabel/never, optin.off, optin.confirm | unchanged (`week.ts:54-55, 139-144`), "Gaat mee" filtered by the switches |
| optin.offLabel / optin.offList (new) | Staat uit / {list}: die gaan niet mee zolang ze uit staan. |
| coach.without | Zonder coach verder |
| coach.done (existing coach.onDone) | De coach staat aan. |
| coach.meet / coach.toToday | Kennismaken / Naar Vandaag |
| coach.noModel | Voor de coach is een sleutel van een taalmodel nodig. Dat kan nu, of later in Instellingen › Coach. |
| coach.connect / coach.later | Taalmodel koppelen / Later |

Interaction: the consent is a form, not a chat turn (D42 card unchanged apart from "Staat uit"). "Zet aan" is the one
Primary; "Zonder coach verder" is a quiet text button. After "Zet aan": success haptic, the result line, and
"Kennismaken" takes the Primary place. No model: the existing model form opens as a pushed page (app) or inline panel
(web); "Later" leaves the coach off with no dead end and no browser.

### Vandaag, the first time
| Key | NL |
|---|---|
| today.first | Je eerste advies komt eraan. |
| today.firstDeck | Zodra je slaap binnen is. |
| (existing) learnRows | Wat we al kennen · Je normaal · {n} van 28 dagen · … |
| (existing) check-in | Even checken · Hoe voel je je? |

The answer area keeps its final size (static `band` blocks, no shimmer); the week strip sits under the top line; the
check-in works and "telt mee in je advies"; "Wat we al kennen" counts fill as the sync moves; the tab bar shows the
chosen functions. Coach on: the note slot says "De coach leest nog mee. Over een paar minuten kent hij je laatste
week." (UI voice, not a coach message). Never a centred "Nog geen gegevens".

### Instellingen › Functies
| Key | NL |
|---|---|
| settings.functions / .value | Functies / {n} van 4 aan |
| fn.settings.lede | Wat uit staat, zie je niet en hoor je niet van de coach. Je gegevens blijven bewaard, dus aanzetten kan altijd. |
| fn.coach (row) | De coach · Aan / Uit › (pushes the existing coach page: consent and model) |
| fn.saved.on / .off | {Functie} staat aan. / {Functie} staat uit. Je tab {tab} is weg. |
| fn.settings.notify | Meldingen die bij een functie horen gaan mee aan en uit. De rest regel je bij Meldingen ›. |

---

## 5. Wide screens (web ≥ 900 px, iPad ≥ 900 pt, the 3440 ultrawide)

Three areas, no wasted margin: the **real sidebar** (it is the preview of the menu, items appear and go as on the
phone), the **step column** (38rem, the settings column), and on step 2 a **live Vandaag** at real size, "Zo ziet je
Vandaag eruit", whose blocks (Gepland row, Eten readout, Gewicht readout, coach note) appear and go with the switches.
It uses the person's own numbers once they are in, otherwise synthetic numbers labelled "Voorbeeld". From 1920 px the
root size grows as everywhere in the app, so at 3440 the preview is the wide Vandaag layout rather than more margin.
The preview column is hidden from assistive tech; the polite announcement carries the change.

---

## 6. Motion and Reduce Motion

| Moment | Motion (Reduce Motion) | Haptic |
|---|---|---|
| Step change | app: native push; web: 150 ms crossfade, focus to the new heading (cut) | — |
| Toggle | 150 ms; consequence line crossfade 150 ms (cut) | selection |
| Tab / sidebar item appears or goes | width 220 ms + label fade 160 ms (instant) | — |
| Week strip tick lands | 150 ms fill (instant) | — |
| Key accepted / refused | result line in place (same) | success / error |
| Zet aan | result line (same) | success |
| Save fails | switch returns + "Niet opgeslagen · Opnieuw" (same) | error |

Never: confetti, mascot, typing dots, looping or breathing indicators, story carousel, a celebration page.

---

## 7. Accessibility

- **VoiceOver / screen readers.** The caption is part of the heading label ("Stap 2 van 3, Functies. Wat wil je
  gebruiken?"); focus moves to it on each step. Toggles are switches (web `<button role="switch" aria-checked>` or a
  checkbox with `role="switch"`; Compose `Role.Switch`), label = function name, description = consequence + reason.
  The preview tab bar and the live Vandaag are `aria-hidden` (a second tab bar would be read as navigation); a polite
  live region says the effect ("Eten uit. De tab Eten verdwijnt."). The direction track is a radio group. The week
  strip is one status element (ticks hidden) announced twice at most.
- **Dynamic Type to AX5.** Switches drop under their text (the GcToggleRow rule); the tab-bar preview becomes a
  sentence ("Je tabbladen: Vandaag, Coach, Week, Verloop"); the fact rows stack label over value; nothing truncates.
  Bold Text and Increase Contrast use the IC tokens.
- **Web at 320 px.** One column, 16 px gutters, no horizontal scroll; five tab labels at 10 px fit at 320. Keyboard: Tab
  through, Space toggles, Enter on the Primary; focus ring 2 px ink, offset 2.
- **Contrast.** Only v4 token pairs: ink on surface/bg ≥ 15.5, ink2 ≥ 7.2, ink3 ≥ 5.07, toggle outline `edge` on
  `surface` 3.94 light / 4.83 dark (≥ 3 for UI components). No metric hue in the flow except the Herstel mark in the
  preview.

---

## 8. Instellingen later, and the existing checklist

- A new root group **Functies** directly after Account (web `frontend/app/settings/page.tsx`, app
  `SettingsScreen.kt`). Same rows, words and reasons as step 2, plus a **De coach** row that pushes the existing coach
  page (the coach cannot be switched by a bare toggle, because on means consent). Toggles save on tap with the result
  line in the row. Every hidden tab's only way back is named in its "Uit" line, and Vandaag's doors to a hidden
  function are removed, not greyed.
- **"Functies" vs "Wat je gebruikt"**: the settings row is **Functies** (short, the owner's word, fits a row); the
  step asks the question in plain words, "Wat wil je gebruiken?".
- **The web's `/setup` page**: the after-login offer is replaced by `/welkom`. The **Aan de slag** checklist stays as
  the "what is still open" list (Vandaag prompt slot and the top of Instellingen): a skipped Garmin key, a coach that
  waits for a model, and the connections that belong to a function that is on (Agenda's with Weekplan, Mealie with
  Eten). Its steps follow the switches.
- Everything is editable in the app (owner rule "app settings parity"); nothing says "go to the web".

---

## 9. What it asks of the backend (high level, for the architect's ADR)

1. **Per-user function switches** for Weekplan, Eten and Gewicht (the coach keeps `coach_profile.enabled`). Stored per
   user like every user table, read by both clients **before the shell draws its tabs**, written per switch.
   Migration: every existing user gets all three on.
2. **The server respects them**, the clients only hide: the coach context, tools, daily note and consent list
   ("Gaat mee" / new "Staat uit") leave out what is off; notifications: Gewicht off → weigh-in off, Weekplan off →
   "Je week" off; the week planner makes no meal slots with Eten off and no plan proposals with Weekplan off; the setup
   checklist filters its steps.
3. **Onboarding progress per user**: step reached and completed-at, separate from `setupDismissedAt`; existing users
   count as completed.
4. **Facts for the smart defaults** (read-only, derived): weigh-ins in the last 90 days (the notification defaults
   already compute the last weigh-in) and days with Garmin food in the last 28.
5. **First-sync progress**: today's `GET /api/sync/status` is enough; adding "days fetched / days planned" (the
   `backfill-days` value) keeps both clients' numbers and words equal.
6. **"No Garmin" answer per user** (§14): the setup checklist drops its Garmin step, Vandaag drops the key banner and
   the watch words, the consent list leaves out what cannot exist. It ends when a key is saved.
7. **No change** to the key path (ADR 0002), the consent rule (ADR 0021 §0) or what is synced. Auto-starting the first
   sync after the key save is a client call (`POST /api/sync`), no server change.

---

## 10. Where the three proposals differed, and what I chose

| Topic | Choice | Why (and from whom) |
|---|---|---|
| Form steps vs coach-led chapters | **Steps in UI voice**; the coach only speaks once a model is on, in the Coach tab | D41: the client cannot speak for the model; fixed "Hoi, ik ben je coach" lines for a coach that is off by default for most people would need an amendment and a disclaimer. Kept from *coach*: the reason next to the request (trust facts), the "Staat uit" consent row, "Kennismaken" as the way out while data comes in. |
| Eten default | **Smart: Aan with Garmin food on ≥ 7 of 28 days, else Uit** | Logging food is the only daily-effort function (*modular*); people who already log in Garmin get it on with the reason (*fitness*'s smart-default idea applied to the evidence we have: `SyncStream.kt:26`). |
| Gewicht default | **Smart: Aan with a weigh-in in 90 days, else Uit** | Same 90-day rule the notification defaults already use (`NotificationModels.kt:152`); weight is sensitive (*coach*). |
| Goal chips | **None** | Every chip maps to a switch the person sees one screen later; the one real goal question (weight direction) is asked where it matters, unanswered by default. |
| Which functions switch | **Weekplan, Eten, Gewicht (+ the coach via consent)** | Even checken, Pijn en stijfheid, Kracht cost nothing until used, and two of them carry the USP or safety (*modular*, *coach*). |
| Live preview | **Both**: real tab bar on the phone (*modular*), real sidebar + live Vandaag on wide (*fitness*) | The tab bar is the honest preview on a phone; the width on the web is used for the real thing. |
| Name | **Functies** in Instellingen; step asks "Wat wil je gebruiken?" | Owner's word; a question reads better as a step title. |
| `/setup` | **Replaced as the after-login page**, the checklist stays as the "still open" list | The checklist is useful for skipped steps; the guided flow is the first impression. |
| Notifications step | **Not in the flow**; existing defaults apply; an in-context offer is *later* | The app cannot receive push yet (`NotifyDict.kt:36`); asking before the first useful moment is the growth.design / Strava mistake. |
| While the sync runs | **Week strip** (*modular*) + **"Wat we al kennen" counts on Vandaag** (*fitness*) + **coach kennismaken** when on (*coach*) | Each answers a different question: how far, what is ready, what can I do meanwhile. |
| Progress indicator | **Text caption only** (not *fitness*'s segments or *coach*'s cairn) | D50. |
| "Liever een formulier", replay, Kracht offer | **Later / dropped** | The flow is already a form; Instellingen › Functies is the replay. |
| No Garmin (owner, added after the merge) | **Ask Ja / Nee in step 1**; "Nee" gets an honest screen and the same steps 2–3 | Apple Fitness and Bevel name what needs a watch instead of hiding it; MacroFactor shows a product can be useful from manual input alone (§14.2). |

**Later (not in this scope):** asking the coach to switch a function (a new card kind), admin presets per user, a
key-shaped message guard in the chat, the in-context notification offer, a one-time Vandaag offer when evidence for
Eten/Gewicht arrives after onboarding, the admin's name on the trust facts, recurring-session detection for the week
plan, an invite link.

---

## 11. What we borrowed (research cited in the three proposals)

| From | What | Source |
|---|---|---|
| Apple Health Checklist | one list of functions that is also the settings page; "inactive" stated, not greyed | [support.apple.com/104997](https://support.apple.com/104997) |
| MacroFactor | honest about the learning period; switching never loses data | [macrofactor.com/welcome](https://macrofactor.com/welcome/) |
| Superhuman | one decision per full screen raised setup completion to over 98 % | [First Round Review](https://review.firstround.com/superhuman-onboarding-playbook.md) |
| Notion | the preview changes while you choose (we use the real tab bar instead of a picture) | [Candu teardown](https://candu.ai/blog/how-notion-crafts-a-personalized-onboarding-experience-6-lessons-to-guide-new-users) |
| Plaid Link / 1Password | say what the credential can and cannot do before asking for it | [Plaid docs](https://plaid.com/docs/link/data-transparency-messaging-migration-guide/), [1Password](https://support.1password.com/secret-key-security/) |
| Garmin Connect (what not to do) | hiding cards with no clear way back; edit lists that offer what the watch cannot fill | [Garmin forum](https://forums.garmin.com/apps-software/mobile-apps-web/f/garmin-connect-mobile-andriod/320902/when-opening-garmin-connect-i-cant-see-some-of-the-items-like-training-readiness-i-must-have-hidden-them-how-do-i-get-them-back-i-have-checked-the-edit-my-day-but-still-not-showing) |
| Apple HIG, NN/g | fast and optional; postpone non-essential setup; carousels do not help | [HIG Onboarding](https://developer.apple.com/design/human-interface-guidelines/onboarding), [NN/g](https://www.nngroup.com/articles/mobile-app-onboarding/) |

---

## 12. Questions for the owner (each with a recommendation)

1. **How far do we go for people without a Garmin?** *Recommend:* an honest "zonder Garmin" path now (Even checken,
   Pijn en stijfheid, Eten without a dagdoel, Weekplan from fixed sessions, the coach), plus **manual weight in v1**
   (it turns on Gewicht and, after 14 logged days, the learning dagdoel). A check-in-based day advice, a calorie start
   from body data, manual workouts and Apple Health stay later and are your call: together they would be a second
   product next to "the dashboard Garmin should have built" (`agent-os/product/mission.md:11`).
2. **Eten: on only for people who already log food in Garmin?** *Recommend: yes* (Aan with ≥ 7 of 28 days logged in
   Garmin, else Uit). Logging food is daily work; one tap turns it on and the dagdoel works at once.
3. **Gewicht: on only when Garmin has a weigh-in in the last 90 days?** *Recommend: yes*, with the reason on the row.
4. **"Uit" hides the Eten and Week tabs; the Coach tab always stays?** *Recommend: yes.* The Coach tab's off page is the
   one place to turn the coach on without knowing Instellingen.
5. **Must every new user bring their own language-model key for the coach?** *Recommend: yes for now* (as today); step
   3 offers "Later" without a dead end, and Vandaag and the week plan work without the coach.
6. **Notifications: offer later instead of in the flow?** *Recommend: later*, after the first workout comes in (without
   a Garmin: after the first sore spot or the first week plan); the app cannot receive them yet.
7. **Do existing users (you) see the flow?** *Recommend: no.* Everything stays on; you get Instellingen › Functies.

### 12.1 Owner answers (2026-12-05, saved on the owner page, read back by the lead)

1. **Further than recommended:** "Verder: ook dagadvies, caloriestart en trainingen invoeren". So v1 for people without
   a Garmin includes: manual weight, a day advice from the check-in alone, a calorie start from body data, and manual
   workouts. Apple Health as a second source was NOT chosen (stays later).
2. Eten on only with food in Garmin (≥ 7 of 28 days): **yes** (as recommended).
3. Gewicht on only with a weigh-in in 90 days: **yes** (as recommended).
4. Uit hides the Eten and Week tabs; the Coach tab stays: **yes** (as recommended).
5. Own language-model key per user, for now: **yes** (as recommended).
6. Notifications offered later, not in the flow: **yes** (as recommended).
7. Existing users don't see the flow: **yes** (as recommended).

No notes were added.

---

## 13. Anti-patterns checked

Avoided: stepper dots or progress bar, hero illustration, story carousel, mascot or typing dots, fake coach messages,
pre-picked answers (direction starts unanswered; switch defaults are stated settings with a reason), greyed rows, a card
per option, bundled permission prompts, centred "no data yet", shimmer, two ink buttons on one screen, confetti or a
"you're all set" page, diet words.

Proposed for `design-anti-patterns.md` (carried from the three proposals, merged):
- "A feature picker whose preview is a picture of a phone or a second, fake tab bar read out as navigation. Let the real
  chrome be the preview, hide it from assistive tech, and announce the change."
- "A default that silently decides for the person. Every default that comes from their data says why, on the row."
- "An onboarding that ends on a 'You're all set' page instead of the first real screen."
- "A greyed-out score or an empty tile for a user without the device that feeds it. Say once what needs the device,
  hide what cannot be filled, and name the one place to connect it later."

---

## 14. People without a Garmin (owner, 2026-12-05: also design for people who may not have a Garmin)

Scope: the onboarding must **see** this group and give it an honest path. It is not a second product: the mission is
"the dashboard Garmin should have built" (`agent-os/product/mission.md:11`).

### 14.1 What works today without a Garmin key and without synced data (checked in the code)

| Area | Without a Garmin today | Where |
|---|---|---|
| Vandaag banner | "Nog geen gegevens. Koppel Garmin in Instellingen." on every open, as long as nothing was ever synced | `frontend/components/status/TodayView.tsx:208-216`; `frontend/lib/i18n/nl/status.ts:349` |
| Vandaag advice | The day call can only be **lowered** by your own input: no readiness and no signs gives `INSUFFICIENT_DATA` (no advice); a check-in energy of 1 or 2 caps it to "rustig aan" / "normaal", an open sore spot caps it too. Energy 3 to 5 without a spot gives no advice at all. The learning and pending words talk about "je horloge" | `backend/core/.../call/TodayCall.kt:32-35, 118-121`; caps `docs/adr/0009-experience-home.md:180-190`; words `status.ts:126-129` |
| Even checken | Works (save and edit all day) | `backend/app/.../web/CheckinController.kt:30` |
| Pijn en stijfheid | Works, with the daily follow-up; it caps the advice | `web/BodyController.kt:27, 40` |
| Eten | Logging works. **No dagdoel, ever**: the target needs Garmin's expenditure or an adaptive estimate from 14 logged days **with weight**, and weight only comes from Garmin | `web/FoodController.kt:121`; `docs/adr/0022-food-log-and-target.md:76, 89`; words `frontend/lib/i18n/nl/food.ts:212` |
| Gewicht | Read only, no manual entry | `web/WeightController.kt:14` (GET only); stream `backend/core/.../sync/SyncStream.kt:24` |
| Weekplan | Works from your fixed sessions and sessions per week; the fallback adds your "usual" sessions from 8 weeks of history, which is empty, so the plan is your fixed sessions only. You mark sessions done or skipped by hand; the automatic "done" match needs Garmin activities | `backend/core/.../planner/CoachProfile.kt:31-32`; `FallbackPlanner.kt:10, 21-25`; `web/WeekController.kt:91-104`; `planner/DoneMatcher.kt:26` |
| Agenda's, Mealie | Work, independent of Garmin | `web/IntegrationsController.kt:117, 158` |
| Coach | Works with your profile, check-in energies, open spots, this week's sessions and logged food numbers; history, usual week, load and weight are empty. *Kennismaken* needs no Garmin data | `backend/core/.../planner/CoachContext.kt:54-110` |
| Dagboek | Entries work; its effects (Wat werkt) and the "moments" need Garmin metrics and Body Battery | `web/JournalController.kt:32`; `docs/adr/0010-journal.md` (Context) |
| Verloop, Trainingen, Kracht | Garmin activities only; no manual workouts. Empty | `web/WorkoutController.kt:27, 44` (GET only) |
| Meldingen | Sore-spot check and "Je week" work (web only); the workout question needs a Garmin activity; the weigh-in stays off without a Garmin weigh-in | `backend/core/.../notify/NotificationPlanner.kt:57-58`; `NotificationModels.kt:176` |
| Aan de slag | The Garmin step is only done when connected, and the list shows while any step is open, so it keeps asking until dismissed | `backend/app/.../coach/ServerSetup.kt:82, 90` |

**What breaks or looks empty:** a nagging banner; watch words on Vandaag; no advice on a good day; Verloop, Trainingen,
Kracht and Wat werkt empty; no dagdoel; no way to record weight; the checklist keeps asking for a key.

### 14.2 How others serve people with and without a device

| App | How it asks | What you get without the device | Source |
|---|---|---|---|
| Apple Fitness on iPhone | It does not ask; the iPhone fills only the Move ring from its motion sensors, Exercise and Stand need a Watch, and the app shows one ring instead of three empty ones | a smaller product that is honest about it | [Apple iPhone User Guide](https://support.apple.com/en-asia/guide/iphone/iph9a08e004e/16.0/ios), [MacRumors](https://www.macrumors.com/2022/06/07/ios-16-fitness-activity-tracking-on-iphone/) (seen: text) |
| Runna | Recording source is a choice; "Record on Device" gives live coaching without a smartwatch | the coaching itself, recorded on the phone | [Runna help: Integrations & Recordings](https://support.runna.com/en/collections/17371745-integrations-recordings) (seen: listing only) |
| MacroFactor | Never asks for a wearable | a formula start, then an adaptive expenditure from logged food and weigh-ins | [MacroFactor welcome](https://macrofactor.com/welcome/) (seen: text) |
| Welltory | The measuring device is a setting (phone camera, strap or watch) | HRV from the phone camera, vendor-validated only | [Welltory help](https://help.welltory.com/articles/4412277) (seen: summary) |
| Bevel | Works on the iPhone, reads Apple Health, names features that need a Watch | most of the app; some features are named as Watch-only | [App Store](https://apps.apple.com/us/app/bevel-all-in-one-health-app/id6456176249), [third-party guide](https://askvora.com/blog/bevel-without-apple-watch-garmin-fitbit-oura) (seen: summary) |

What we take: ask once and plainly (Runna, Welltory), say what needs the device instead of a grey score (Apple,
Bevel), and know that manual weight plus a food log is enough for a learning dagdoel (MacroFactor). What we leave: a
phone-camera sensor (Welltory) is a new product, not an onboarding answer.

### 14.3 The flow without a Garmin

- **Step 1, "Heb je een Garmin?"** A two-option answer track (D72 answer style), nothing pre-picked; the key part
  appears only after **Ja**. "Ja" keeps "Later koppelen" (the person has a watch but no key yet: the checklist keeps the
  Garmin step and the strip says "Nog geen Garmin gekoppeld · Koppelen ›"). **Nee** shows:

| Key | NL |
|---|---|
| nogarmin.title | Zonder Garmin |
| nogarmin.works.label / .works | Dit werkt / Even checken, pijn en stijfheid, je weekplan, eten bijhouden en de coach. |
| nogarmin.not.label / .not | Dit niet / Je herstel, slaap en trainingen, een dagdoel voor eten en je gewicht. Die komen uit Garmin. |
| nogarmin.later | Krijg je later een Garmin? Koppel hem in Instellingen › Koppelingen. Je geschiedenis komt dan mee. |
| nogarmin.next | Verder zonder Garmin |

- **Step 2 without a Garmin.** No strip, no Garmin reasons; the lede's second sentence becomes "Wat je bijhield blijft
  bewaard, dus later aanzetten kan altijd." (we fetch nothing, so "we halen alles wel op" would be untrue). Weekplan **Aan**; Eten **Uit**, its on-line becomes "Bijhouden
  wat je eet. Zonder Garmin nog zonder dagdoel."; Gewicht has **no switch** but the sentence "Kan nog niet zonder Garmin:
  je gewicht komt nu alleen uit Garmin." (v4 §4: hidden, not greyed). Smart defaults are replaced by plain defaults and
  say nothing about history. The direction question appears with Eten on.
- **Step 3 without a Garmin.** The same consent; "Gaat mee" leaves out what cannot exist (je herstel, je trainingen en
  hoe ze gingen, je gewicht).
- **Vandaag without a Garmin.** No banner and no strip. Top line "Zaterdag 5 december · Zonder Garmin". The check-in
  is the first read:

| State | Headline (s1 / s2) | Under it |
|---|---|---|
| before the check-in | Hoe voel je je vandaag? / Je antwoord bepaalt je advies. | Even checken, then Eten (logged kcal, no target), the week door |
| energy 1, or a sore spot that caps to EASY (existing call) | Rustige dag. / Beweeg vandaag licht. | "Vooral door je lage energie." (existing reason words) |
| energy 2 (existing NORMAL cap) | Gewone dag. / Train zoals gepland, niet harder. | "Vooral door je lage energie." |
| energy 3 to 5, no spot | Je voelt je goed. / Volg je plan. | "Zonder Garmin zeggen we niets over je herstel of je slaap." (new words) |

  Never a score, never the Presteren · Herstel · Slaap answers, never "je horloge". Verloop's Trainingen segment says
  "Zonder Garmin zijn er geen trainingen. Je dagboek en je plekken staan hier wel."
- **Connecting later: one place.** Instellingen › Koppelingen › Garmin (the existing key form). Instellingen › Functies
  carries one line "Je gebruikt GarminCoach zonder Garmin. Garmin koppelen ›" that goes there. After the key: the first
  sync starts, the strip appears on Vandaag, the history arrives as for everyone, and Gewicht becomes a switch (Uit)
  with its evidence line. Nothing switches by itself; "Uit hides, never deletes" holds both ways.

### 14.4 What the product needs, split three ways

**Works in the onboarding now** (only the onboarding and its words change): Even checken; Pijn en stijfheid; the cap
"rustig aan" from low energy or a sore spot; eten bijhouden without a dagdoel; Weekplan from fixed sessions with
done/skipped by hand; Agenda's and Mealie; the coach with profile, check-ins, spots, plan and logged food; Dagboek
entries; the sore-spot and week notifications on the web; connecting a Garmin later through the existing key form.

**Small additions for v1** (so the path is not broken):
1. Store the "Nee" answer per user; the checklist drops its Garmin step and Vandaag drops the key banner.
2. No-Garmin words: the Vandaag headline when there is no advice, no "je horloge"; the empty Verloop segments say why.
3. The Gewicht row as a sentence and the Eten row's "zonder dagdoel" line.
4. The consent list leaves out Garmin-only items (the same mechanism as "Staat uit").
5. **Manual weight** (recommended, owner question 1): one write path and a field on the Gewicht page. It turns on the
   Gewicht function and, after 14 logged days, the existing learning dagdoel (`docs/adr/0022-food-log-and-target.md:89`).
   It is the only item that adds a write endpoint; the architect's ADR decides it.

**Later / owner decision:**
- A day advice from the check-in that can also say "go" (today the check-in only lowers; that changes the call rules
  of ADR 0009 §5.3).
- A calorie start from body data (height, age, sex: new sensitive fields; ADR 0022 says the UI never guesses, `:76`).
- Manual workouts (Trainingen, load, Wat werkt without a watch).
- Apple Health as a second source (steps, workouts, weight from the iPhone): a new data source and its own ADR.
- A phone-camera heart-rate measurement: not in scope.
