# Vandaag, UX batch 1 (BL-206): rulings and build index

Architect, 2026-12-16, on branch `t3/ui-ux-agent-design-references` (46a12da4). Docs only. Source:
`docs/design/ux/2026-12-16-vandaag.md`, with the owner's yes to both questions and to all five items. This file is the **index**; the binding
text stands where each ruling points. Where this file and a binding text differ, the binding text wins: report it.

Short paths used below:
- web: `WC/` = `frontend/components/status/`, `WL/` = `frontend/lib/`, `WT/` = `frontend/tests/`
- app: `SH/` = `mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/`, `UI/` = `mobile/ui/src/commonMain/kotlin/dev/opencoach/mobile/ui/`,
  `ST/` = `mobile/shared/src/commonTest/kotlin/dev/opencoach/mobile/`, `UT/` = `mobile/ui/src/jvmTest/kotlin/dev/opencoach/mobile/ui/`

**No REST change, no backend change, no migration.** Every input is served already: `fits.avoid[].because/part`, `recovery.metrics[].sign/off/farOff`,
`verdict.provisional` (`backend/core/src/main/kotlin/dev/opencoach/core/status/StatusService.kt:146-147`).

**Order:** frontend, then mobile. Two parity tests read ADR 0024 §4.3 and are **red from this docs change until their client is built**:
`WT/checkinWordsParity.test.ts:27` (expects two rows) and `UT/RedesignWordsParityTest.kt:40-45` (expects 15 rows; it becomes 22:
minus `checkin.self`, plus 8). So main is green only with all three commits together.

---

## Rulings

### U1. The sign on a planned session
Binding: ADR 0014 **S29**; look: `docs/design/v5/system.md` §13.2; cases: `planSign` (21).
Fact: nothing compares plan and advice today. The steps exist on both sides: web `WL/planWeek.ts:66-69`; app `SH/text/PlanText.kt:98-99` and
`SH/text/StatusText.kt:216-222`. The kind to sport table is in `PlanModels.kt:38-51` (backend core), copied into the case file.
Ruling:
- "Zwaarder dan je advies" / "Harder than your advice", else "Liever niet: je {part}" / "Better not: your {part}", else nothing. `{part}` is
  the existing phrase: web `WL/bodyParts.ts:94`, app `BodyParts.phrase` (`SH/text/Texts.kt:58`).
- Mark: HARDER = the small stair filled to **today's** step, in `ink`. BETTER_NOT = the severity mark of that part from `recovery.spots[]`; part
  not in that list = no mark.
- The sign is the last part of the row's one spoken label. No extra link, no button, no hue.
- Only on Vandaag: not on the Week page, the onboarding preview, a rest day, without a plan, or with the Week function off.
- **Web: several sessions today = one row per session**, each its own link, in the same card, so each can have its sign. Today they are joined
  into one line (`frontend/components/week/TodayPlan.tsx:16-40`). The app already draws a row per session.

### U2. The headline does not say "as planned" beside a heavier session
Binding: ADR 0014 **S30**; cases: `plannedHeadline` (11).
Fact: web `WL/status.ts:258-277,280`, `WL/checkinVerdict.ts:63`, called from `WC/TodayView.tsx:360,391`; app `SH/text/StatusText.kt:203-214,336-355`,
`PlanText.hasPlannedSession` (`PlanText.kt:539`), called from `UI/screens/today/TodayScreen.kt:340`.
Ruling: only the yes/no input changes ("planned today" becomes "planned today and nothing heavier"); all sentences exist already. DONE
counts, SKIPPED does not. A step the client does not know counts as fitting.

### U3. The reason line in the hero
Binding: ADR 0014 **S31**; words: `docs/design/v3/system.md` §9.2; look: v5 `system.md` §4 and `v5-3-floodlight-cobalt.md` §2.1;
app fold: v5 `system.md` §13.4; cases: `heroReason` (34).
Fact: the reason stands in the why card, under the fold: web `WC/VerdictHeader.tsx:220-237,278-299`, `WL/status.ts:318-387`; app
`TodayScreen.kt:744-774`, `StatusText.kt:391-443`.
Ruling:
- One line under sentence 2, at most two causes, never a cause the headline already names. The line is one link to the page of the first
  cause it **shows**.
- The reason stands in one place per page. With a hero line the why card has no "Vooral door".
- App only: when the five check-in words would not fit, the line leaves the hero at step 3 (after the readout charts, v5 §13.4) and goes
  back to the why card. The web always keeps it.
- In a case with `card: OWN` (evening, after a session, no night, learning, feeling lower, check-in call) each client keeps the why card it has
  today. The two clients differ there today; not part of this batch. *(2026-12-24: one order for both, ADR 0014 S31.6.)*

### U4. "Normaal" has one meaning: the 28-day range
Binding: ADR 0014 **S32** (and S8c, S9a notes), ADR 0020 W17, v3 `system.md` §7, §9.2, §9.3; cases: `lastSevenDays` (6).
Fact: off = outside the 28-day range **or** worse than the last 7 days (`RecoveryRules.kt:63`); far off is always outside the range (`:64,73-81`).
So "onder je normaal" can be untrue for a mover, never for `behindFar`. Which values count as off does **not** change.

| Words | Web | App (`SH/i18n/V3Dict.kt`) | Ruling |
|---|---|---|---|
| behindAll | `WL/i18n/nl/status.ts:79`, `en:71` | `:359`, `:683` | "… zijn vandaag alle drie minder goed." / "… are all worse today." |
| movers | `nl:122-130`, `en:110-118` | `:390-396`, `:714-720` | "lagere HRV", "hogere rusthartslag", "lagere Body Battery", "lagere slaapscore", "weinig energie" (EN in S32) |
| allThree | `nl:209`, `en:196` | `:449`, `:773` | ": vandaag alle drie minder goed." / ": all three worse today." |
| receipt cap sentence | `nl:370-377`, `en:353-354` | `:516`, `:840` | "Eén signaal maakt het …", "Twee signalen maken het …"; EN without "outside your normal". Number words stay as each client has them |
| Herstel card, take sentence | `WC/DomainView.tsx:153-161` | `UI/screens/today/DetailV4.kt:192-197` | adds ", maar hoger/lager dan de laatste 7 dagen" when IN_RANGE and WORSE |
| method text Herstel | `nl:415`, `en:391` | `:554-556`, `:878-879` | below |

Method text (bound here, both clients):
- NL ": Hersteld = HRV, rusthartslag en Body Battery in orde; Nog bezig = één of twee niet; Achter = alle drie niet, of één heel ver buiten je
  normaal. In orde = niet aan de slechte kant van je normaal en niet duidelijk slechter dan je laatste 7 dagen."
- EN ": Recovered = HRV, resting heart rate and Body Battery in order; Still recovering = one or two not; Behind = all three not, or one far
  outside your normal. In order = not on the wrong side of your normal and not clearly worse than your last 7 days."

**Stays**, because it is about the 28-day range or a normal week: `behindFar`; the place words (web `nl:208`, app `placeWord`); band, legend and
chart words; `WL/i18n/nl/v2.ts`; `DaysDict.kt`; `WorkoutsScreenDict.kt`; `lead.none`; building and muchMore ("meer dan normaal deze week").
**Out of scope:** texts no screen draws (web `WL/call.ts`, `rangeLine` in `WL/range.ts`, `v2Reason` in `WL/v2.ts`, `WL/i18n/nl/day.ts:286-297,326`;
app the reason functions of `TodayText`, `CallText.reason`, `WeekText.reasonLine`, `Nl.kt:93-103,135`). Remove them in a cleanup, not here.
**Backend:** one hit, `CoachChatService.kt:587`, an example inside the model prompt; nobody reads it. Out. Command:
`git grep -niE "normaal|your normal|your usual" -- backend/core/src/main backend/app/src/main`.

### U5. The check-in card: one tap
Binding: v5 `system.md` **§13.5** (every state), ADR 0024 §4.3 (words), v4 `decisions.md` D3, D5, D6, D7.
Fact: web `WC/CheckInPanel.tsx:217-247` and app `TodayScreen.kt:1259-1300` draw a compact card without answers. After a tap the web line changes at
the top of the card, away from the thumb (`CheckInPanel.tsx:255-290`).
Ruling, what is easy to miss:
- The compact card goes completely, and with it `checkin.self`. No Primary in any state.
- Provisional words follow the served `verdict.provisional` on both clients. Today the web works it out itself from "night is not IN"
  (`CheckInPanel.tsx:114`, same outcome) and the app from "night PENDING" (`TodayScreen.kt:1275`, so a MISSING night gets the wrong words); both
  read the served field instead.
- Energy already stored and only spots due: the five words still stand there, with the stored word selected (web `openQuestions`, `CheckInPanel.tsx:53-56`,
  drops it today).
- A failed save names the word the person tapped, so the client keeps the failed value. "Opnieuw" sends that value once more. App: `TodayStore`
  holds only which track failed (`SH/state/Stores.kt:141-143,177-195`).
- "Nog 3 plekken" opens **all** due spots. "+1 plek" goes (`CheckInPanel.tsx:347-351`).
- Web tick: the icon has the same class as the card (`CheckInPanel.tsx:31` against `WC/status.css:368,374`), so the card's padding and background land on it.
  Give it a class of its own.
- Web "Vraag je coach" in the answered card keeps the 16 side padding (`WC/status.css:221-228`).
- The order of saving (one request per track at a time, the last waiting tap next, when "Meegenomen" may stand, focus around
  "Opnieuw") is bound in §13.5 "Saving, both clients" since the web review of 2026-12-16; the app follows the same rules.
- The spot page is unchanged: "Niet opgeslagen · Opnieuw".
- App EN: `V4Dict.kt:105-112` says "counts in your advice"; the ADR table's "counts towards your advice" replaces it.

### U6. A failed refresh keeps the age
Binding: v4 `decisions.md` **D16**, amendment 2026-12-16.
Fact: web `WC/SyncControl.tsx:57` replaces the age with the failure, while the label (`:60`) still says only the age. The app keeps the age but says
nothing: `fetchNow` (`Stores.kt:209-225`) puts the failure in `action.error`, which no screen shows, and takes `DISABLED` as success
(`SH/api/SettingsDto.kt:27`).
Ruling: text "Ophalen lukte niet · Bijgewerkt 07:12", label and live region the same. The app needs one flag "last fetch failed" in `TodayStore`
(request failed or `DISABLED`), cleared by the next start and by a newer `lastSyncedAt`, read by Vandaag and Verloop. The app word is new there;
it equals the web's `sync.failed` (`WL/i18n/nl/status.ts:273`, `en:260`). The hero's own "Nu ophalen" keeps its sentence on the web
(`WC/VerdictHeader.tsx:98-140`).
Out: Instellingen's own fetch button (`UI/screens/settings/SettingsScreen.kt:339`). Out, worth a backlog row: the web says "Net bijgewerkt" after
about 9 s also when the sync itself failed on the server (`SyncControl.tsx:46-50` does not look at the outcome).

---

## Case table
`docs/adr/0014-today-line-cases.json`, 72 cases. **All inputs and expected values were derived by hand** from S29–S32 and the existing words; none was
copied from a running server. A case that fails is a finding for the lead, not a value to adjust.
- Web: read as `WT/checkinWordsParity.test.ts:7` reads its ADR.
- App: `mobile/shared/build.gradle.kts` passes such files as a system property to `jvmTest` (`:67` and on); add `gc.todayline` =
  `../docs/adr/0014-today-line-cases.json` in the same form.
- The rules belong in shared code (`WL/`, `SH/text/`), not in a component, so the case test needs no screen.

---

## Frontend: files to change
| File | For |
|---|---|
| `frontend/lib/status.ts` | U2, U3, U4 |
| `frontend/lib/planWeek.ts` (or one new file beside it) | U1 |
| `frontend/lib/checkinVerdict.ts` | U2 |
| `frontend/lib/i18n/{nl,en}/status.ts` | U1, U3, U4, U5 (the `checkin.*` keys by their ADR names; `{n}`, `{answer}` as text) |
| `frontend/components/week/TodayPlan.tsx` | U1 |
| `frontend/components/status/TodayView.tsx` | U1, U2, U3, U5 |
| `frontend/components/status/VerdictHeader.tsx` | U3 |
| `frontend/components/status/CheckInPanel.tsx` | U5 |
| `frontend/components/status/SyncControl.tsx` | U6 (Verloop uses the same component, `VerloopView.tsx:19`) |
| `frontend/components/status/DomainView.tsx` | U4 |
| `frontend/components/status/status.css` | U1, U3, U5, U6 (wraps). `.v4-check-compact`, `.v4-check-ask`, `.v4-check-self` go (`:759-765`) |
| `tools/fixtures/`, `tools/fixtures/README.md` | new states, below |

`AllNumbersView.tsx:80` has a comment with the old receipt words.

## Mobile: files to change
| File | For |
|---|---|
| `SH/text/StatusText.kt` | U2, U3, U4 |
| `SH/text/PlanText.kt` | U1, U2 |
| `SH/i18n/V3Dict.kt` | U1, U3, U4, U6 |
| `SH/i18n/V4Dict.kt` | U5: `checkCount`, `checkCountPending`, `savedLine`, `savedPendingLine` go |
| `SH/state/Stores.kt` | U5 (failed value), U6 (fetch failed) |
| `UI/i18n/RedesignDict.kt` | U5: the ADR 0024 §4.3 rows (`:38,:61` hold `checkin.self`) |
| `UI/screens/today/TodayScreen.kt` | U2, U3, U5, U6; fit ladder `:462-481` |
| `UI/screens/today/TodayParts.kt` | U1 (`PlanBlock` `:208-250`); tags `CHECK_ASK`, `CHECK_SELF` `:112-114` (the second goes) |
| `UI/screens/plan/PlanParts.kt` | U1: `WorkoutRow` `:173-261`, as an optional input only Vandaag fills |
| `UI/screens/today/DetailV4.kt` | U4 |
| `UI/components/V4.kt` | U6: `UpdatedButton` `:135-163` |
| `UI/screens/days/VerloopScreen.kt` | U6: `:128-139` |
| `mobile/shared/build.gradle.kts` | case file |

---

## Tests and fixtures that hold an old text or rule

### A. Words (U4)
`git grep -nE "onder je normaal|boven je normaal|buiten je normaal|anders dan je normaal|je lage energie|below your normal|above your normal|outside your normal|off your normal|your low energy" -- frontend/tests mobile/shared/src mobile/ui/src tools/fixtures`
- Web, change: `WT/status/behindLead.test.tsx` (:78-79, :167, :174, :184), `WT/status/copy.test.ts` (:163, :167, :281), `WT/status/pages.test.tsx:81`,
  `WT/status/richTextMarkJoin.test.tsx` (:30-37, :76-83), `WT/status/week.test.tsx` (:581, :598), `WT/nogarmin/Today.test.tsx` (:75, :83).
- Web, keep (place words, far off): `behindLead.test.tsx` (:51-73, :113, :193), `copy.test.ts` (:241-242), `WT/insights/components.test.tsx`,
  `WT/insights/lib.test.ts`, `WT/status/TodayView.test.tsx` (one hit, the Herstel row).
- App, change: `ST/StatusTextTest.kt` (:89, :100, :264, :265, :398, :470-471, :556-557, :564), `ST/WeekTextTest.kt` (:410, :412, :420),
  `UT/BecauseLinkUiTest.kt:70`, `UT/components/RichTextMarkJoinTest.kt` (:44, :106).
- App, keep: `StatusTextTest.kt` (:112-128 place words, :432-499 far off), `DaysTextTest.kt`, `TodayTextTest.kt`, `WorkoutTextTest.kt`.
- `tools/fixtures/README.md:182` describes `behind-normal` with the old line.

### B. Where the reason stands (U3)
`git grep -nE "v3-because|v5-why|TodayTags\.(WHY|BECAUSE)" -- frontend/tests mobile/ui/src/jvmTest`
- Web: `behindLead.test.tsx` (:184-189, :204-205), `richTextMarkJoin.test.tsx` (:76-83), `WT/status/TodayGoal.test.tsx` (:87, :290-292),
  `WT/status/TodayLayout.test.tsx:72`, `WT/status/CoachNote.test.tsx` (:188, :207), `WT/nogarmin/Today.test.tsx` (:75, :83, :91, :126; check-in calls keep
  their card), `WT/status/TodayView.test.tsx` (:131-133, :381, :390, :435, :454).
- App: `BecauseLinkUiTest.kt` (:63-85), `UT/snapshot/TodayColourUiTest.kt` (:156-167: the reason is inside the why card), `UT/snapshot/BehindNormal.kt` (double).

### C. Headline (U2)
`git grep -nE "zoals gepland|as planned|van plan was|what you planned" -- frontend/tests mobile/shared/src/commonTest mobile/ui/src/jvmTest`
- Web: `behindLead.test.tsx` (:61, :99, :101), `copy.test.ts` (:84-88), `WT/week/Today.test.tsx` (:91-112), `WT/nogarmin/Today.test.tsx` (:60-68).
- App: `StatusTextTest.kt` (:291-296, :444, :488-499), `ST/PlanOccurrenceTest.kt` (:115-118). They stay true as long as the planned session is not heavier.

### D. Plan row (U1)
- Web: `WT/energy/gepland.test.tsx`, `WT/status/v52WebParity.test.tsx` (:184-210), `WT/week/Occurrences.test.tsx:142`, `WT/week/Review1.test.tsx:83-84`,
  `WT/workouts/builder.test.tsx:371-373`, `TodayLayout.test.tsx` (:172-217).
- App: `UT/NoGarminFixUiTest.kt:333` calls `WorkoutRow`.

### E. Check-in card (U5)
`git grep -nE "Zelf invullen|Vertel het de coach|v4-check|v5-ask|CHECK_ASK|CHECK_SELF" -- frontend/tests mobile/ui/src/jvmTest mobile/iosApp`
(hits in `FoodDraft.test.tsx`, `FoodDraftTest.kt` and `FoodPhotoButtonTest.kt` are the food form's own "Zelf invullen": keep).
- Web: `WT/checkinWordsParity.test.ts:27`; `WT/nogarmin/Today.test.tsx` (:57, :121-179; :143-151 forbids a visible "Hoe voel je je?", which stays true on a check-in
  call while the headline asks); `WT/onboarding/Round2.test.tsx` (:77, :83, :148); `WT/status/CoachNote.test.tsx` (:181, :187, :202); `TodayGoal.test.tsx` (:101, :116,
  :151-157); `TodayLayout.test.tsx` (:64, :74, :123-131, :157, :186-196, :219-220); `TodayView.test.tsx` (:44 helper, :165-389); `v52WebParity.test.tsx` (:222-243);
  `v5Polish.test.tsx:410`; `WT/week/Today.test.tsx` (:48, :134, :175). Spot page, keep: `pages.test.tsx` (:191-205).
- App: `UT/TodayRedesignTest.kt` (19 tag hits; :214-310 test the compact card), `UT/SpotFlowTest.kt` (:159-207), `UT/FeelDueSpotUiTest.kt:235`, `UT/CoachTabTest.kt:66`,
  `UT/RedesignWordsParityTest.kt` (:40-45), `UT/snapshot/TodayFoldTest.kt` (:138, :144, :169: the assertion moves to the energy track, `TodayTags.ENERGY`),
  `UT/snapshot/TodayRedesignSnapshotTest.kt` (:160-173), `mobile/iosApp/UITests/TodayRedesignUITests.swift` (:83-89, :152-156).
- `StatusText.strip` (`StatusText.kt:850-893`) and its tests (`StatusTextTest.kt:157,188,228`) are drawn by no screen: leave.

### F. Refresh (U6)
- Web: `v52WebParity.test.tsx` (:250-256), `v5Polish.test.tsx` (:390-395). App: `ST/StatusStoreTest.kt` (:80-95).

---

## New fixture states (BL-209)
`tools/fixtures/` (web pictures and the UX check afterwards). `{"$extends", "$merge"}` replaces **top-level** keys only (`tools/fixture-server.mjs:79-85`), so a change
inside `verdict` writes the whole `verdict`. Every served status there is phase MORNING today.

| Scenario (name is the builder's) | What it holds | Shows |
|---|---|---|
| careful day, heavy plan | EASY; because HRV and resting heart rate; resting heart rate IN_RANGE with sign WORSE; a HARD session planned today; an accepted week | U1, U3, U4 |
| normal day, heavy plan | NORMAL, a HARD session planned, no other | U1, U2 |
| good day, sore spot's sport | GO, a PATTERN `avoid` row for the planned sport | U1 |
| two sessions | one that fits, one heavier | U1 rows |
| spots due | 3 spots unanswered; once with energy open, once with energy stored | U5 |
| evening | phase EVENING; check-in open, and answered | U5 |
| provisional | night PENDING, and MISSING | U5 |
| save fails | the check-in PUT answers 500 | U5 |
| sync fails | `POST /api/sync` answers an error, and once `DISABLED` | U6 |

"Coach off" exists (`coach-off`). The app takes the contract fixtures `docs/adr/0014-fixtures/` (evening, pending, missing, feel exist) and doubles in the style of
`UT/snapshot/BehindNormal.kt`.

## What only a build can show
- The fold numbers in v5 §13.4 are calculated; `TodayFoldTest` decides. If the energy track does not fit at step 5 on iPhone 17, stop and report.
- English, dark, 360 px, large text and wide have no picture of the new screen yet; the design review looks at them.
