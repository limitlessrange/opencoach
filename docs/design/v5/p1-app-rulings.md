# P1 app tickets: design rulings (2026-12-22)

For one builder. Two bundles, in this order: **H** (large text and accessibility: #77, #87, #82, #88, #81, #89, #90, #92) and
**I** (#78, #79, #80, #91, #93, #94). Code read at `b99f45cd`; line numbers are of that commit.

Paths: `ui/` = `mobile/ui/src/commonMain/kotlin/dev/opencoach/mobile/ui/`, `shared/` = `mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/`,
`ios/` = `mobile/iosApp/OpenCoach/`.

"Large text" below = `Gc.a11y.accessibilitySize`: AX1 to AX5, and the switch "Grote letters en veel contrast" (AX1). **At normal text
sizes nothing in bundle H may change a pixel**, except where a section says so. Existing default-size snapshots are the check.

| Ticket | State |
|---|---|
| #77, #87, #81, #82, #89, #78, #79, #80, #91, #94 | true, ruled below |
| #88 | half no longer true: `GcButtons.kt:104-116` binds the glyph already; the "↗" and eleven other places are true |
| #90 | true only for the native bar (`ios/OpenCoachApp.swift:1499-1517`); the Compose control sizes by its labels |
| #92 | true for `stoneBg`; the `AccentColor` asset has its four variants already, only the in-app switch is ignored |
| #93 | no longer true as written: Dagboek is no tab any more (ADR 0024 §4.4, `ios/ShellModel.swift:15-46`). What is left is six tabs with Energie on |

---

# Bundle H

Build order inside the bundle: #82 (sizes) → #77/#87 (the text layer) → #88 (in the same layer) → #81 → #89 → #90 → #92.

## #77 + #87 Words that break inside

### Ruling

A word is never cut without a sign. Four steps, taken per chunk (the text between two spaces, with its comma or its " ›"), only at
large text, and only when the chunk is wider than its own line:

1. **It fits on a line of its own:** it moves there whole. (Works today.)
2. **It has points in the table:** it breaks at the **last** point whose first part plus "-" fits, then the same for the rest. A **drawn
   "-"** stands at the end of the line.
3. **It has no points** (free text: a food name from the coach, an own activity, a recipe, a user's name): this **one text** gets smaller until
   its widest chunk fits, no smaller than that role's own AX3 size (body 53 → 40, subheadline 49 → 37, footnote 44 → 33). The whole text, never the one
   word: two sizes in a sentence look like emphasis. Line height by the same factor.
4. **Still too wide at that floor:** at the floor size, break with a drawn "-" after a vowel that is followed by one consonant and a vowel, or
   between two consonants after a vowel, the last such point that fits, at least 3 letters on both sides. None found: the last letter
   that fits, still with the "-".

What VoiceOver reads and what tests find stays the original string (`spokenAs`, as now).

- **The drawn hyphen** replaces "no drawn hyphen for now" (`docs/design/v4/polish-b1.md` §8 ruling 1). No engine support is needed: the helper
  knows the line width, so it inserts "-" + the soft hyphen (`SoftHyphens.SHY`) at the **one chosen point per line** and nowhere else. First part + next
  part is wider than the line, so the break is certain and the "-" is always last on its line. `strip` removes the pair "-" + SHY, never a "-" alone.
- A chunk with its own hyphen ("Garmin-instellingen") already breaks after that one, with the sign drawn. Measure its parts, not the whole.

### Where

- **Every text, by one layer.** Today 96 files draw with Material's `Text`; only some calls go through `BreakText`. New
  composable **`Text`** in `ui/components/` (own file, same parameters as Material's, one overload for `String`, one for `AnnotatedString` with `inlineContent`)
  that does the steps above and calls Material's. Screens change only their import. `BreakText`, `rememberAxBreaks` and
  `rememberAxBreaksRich` (`ui/components/AxBreaks.kt:37-104`) become calls to it.
- A lint test (as `InvisibleCharsLintTest`) fails on `androidx.compose.material3.Text` in any file but that one.
- **Left alone:** `maxLines = 1` or `softWrap = false`, styles `chart`, `tab`, `score`, text drawn on a Canvas, text fields.
- The line width is measured as now (the `layout` modifier, `AxBreaks.kt:45-49`). Steps 2 to 4 run only for chunks of 8 letters and more, so
  a normal screen measures nothing. **At an accessibility size every chunk of 4 letters and more is measured** (lead, 2026-12-22, after the review: "Je nor / maal" beside a value):
  a narrow column breaks short words too. A chunk is measured as it is drawn: with the weight, size and family of its own spans.
- `KvRow` puts its value under the label at an accessibility size: two columns leave no room for either.
- An address, a path or a name with "_" breaks after "/", ".", ":", "_" or "@" and gets no "-": a sign that is not part of it would be typed over.

### The table (`shared/text/SoftHyphens.kt:18-48`)

How it was found: every word of every NL and EN dictionary (3,097 words) measured in Archivo 640 and 750 at AX5 body (53) with a capital, against
**303 pt**, the narrowest text column of a phone (375 wide, gutter 20, card padding 16). The other widths: 321 (393 in a card), 335 (375 flat), 353 (393
flat). At 303 a word of **10 letters** can be too wide, and one of 13 nearly always is; about 250 words are. Every part below fits with its "-".

**Change** these entries, whose parts were too wide themselves (that is why "gesyn/chroniseerd" still broke anywhere):

```
ge·synchro·ni·seerd   synchro·ni·seren   synchro·ni·satie   voor·zichtig·heid   inten·siteits·minuten
begin·wacht·woord   server·confi·guratie   keuken·ingre·diënt   keuken·ingre·diënten   gezond·heids·raad
dag·gemid·delde   gebrui·kers·naam   omge·vings·variabele   op·ge·schreven   uit·ge·schakeld
```

**Add:**

```
aandoe·ning aange·geven aange·maakt abdom·inals acclima·tization adduc·toren admin·istrator agenda·links agenda·titels ant·woorden
appear·ance appoint·ment associ·ation associ·ations auto·matisch beant·woorden beant·woordt behandel·advies beheer·ders bescha·digd
beschik·baar beschrij·ven bij·voorbeeld binnen·komen binnen·komt bloed·suiker body·weight bood·schappen boter·hammen boven·benen
buik·spieren bèta·blokker carbo·hydrates classifi·cation compar·ison compo·sition configu·ration connec·tions contro·leren
conver·sation cross·trainer dagboek·item dag·waarden database·rol discon·tinuous door·gegeven energie·gegevens environ·ment
every·where explan·ation foto·grafeert gastroc·nemius geblok·keerd geboorte·jaar gecontro·leerd gekopi·eerd gekop·pelde gemar·keerd
gemeen·schap gemid·delde gereed·heid gezond·heid gezond·heids·gegevens gister·ochtend groten·deels herha·lingen herin·nering
herstel·signaal herstel·sleutel herstel·zorg heup·buiger hoeveel·heid inge·bouwde in·schakelen kennis·maken klaar·maaltijden
koppe·lingen lichaams·log maintain·ing manage·able measure·ment mee·gestuurd netwerk·fout non·recovering notifi·cation om·gerekend
onder·armen onder·benen onder·broken onder·delen onder·houden ont·koppelen ont·spannen onzicht·baar on·boarding on·onder·broken
op·gebouwd op·gehaalde op·gehoogd op·genomen op·geslagen over·reaching pannen·koek perfor·mance phos·phorus photo·graph
prescrip·tion procent·punt reserve·model richt·waarde samen·hang samen·hangen sand·wiches sauna·dagen schat·tingen scherm·gebruik
schomme·ling schouder·blad server·adres sport·massage·dagen start·com·mando stretch·dagen stuur·tekens sugges·tions terug·kijken
terug·zetten test·melding toe·gevoegd toe·gevoegde toe·stemming tussen·door uit·schakelen unbal·anced uninter·rupted unpro·cessed
unreach·able van·ochtend veran·derde veran·deren verloop·datum verplaat·sen verschij·nen verscho·ven versleu·telde verwij·deren
ver·brandde voor·gekomen wacht·woord weeg·dagen weeg·schaal week·oordeel wegge·laten zoek·woorden zondag·avond
rotator·cuff knie·holte voet·zool boven·rug onder·rug
```

**Spot names (#87): a rule, not forty entries.** `BodyParts` joins side and part ("Linkerheupbuiger", `shared/i18n/Nl.kt:209-213`). In
`points()` (`SoftHyphens.kt:60`): a word that starts with "linker" or "rechter" and has 3 or more letters after it gets a point after that prefix, plus the
points of the rest from the table: linker·heup·buiger, rechter·achilles·pees, rechter·enkel, linker·voet·zool, rechter·rotator·cuff.
The same for a food head that is itself in the table: eiwit·pannen·koek.

### Test

JVM test in `ui/src/jvmTest`: read the string literals of `shared/i18n/*.kt` (as the invisible-characters lint reads them), plus
`BodyParts.label` of every part with both sides in NL and EN. For AX5 at 303 and 321: each word fits whole, or all its parts fit with "-". A new word that fails
names itself in the failure; the fix is one table entry. So the table can never fall behind again.

### Snapshots

| Screen | Width | Text | Must show |
|---|---|---|---|
| Vandaag, two sore spots (rechterachillespees, linkerheupbuiger) | 375, 393 | AX5 | "Linkerheup-/buiger" and "Rechter-/achillespees" with the "-" at the end of the line, in Je lijf and in the check-in |
| Spot page linkerheupbuiger | 375 | AX5 | eyebrow and head whole or with a "-" |
| Eten, foods "Ovengebakken zalm", "Sperziebonen", "Zoeteaardappelstamppot" | 375 | AX5 | step 2: "Oven-/gebakken" · step 3: whole, a little smaller (about 46) · step 4: at 40, cut with a "-" |
| Instellingen › Garmin ("gesynchroniseerd") | 393, 375 | AX5 | "Gesynchro-" or "Gesynchroni-" at the end of a line, never "Gesyn" without a "-" |
| Vandaag | 393 | default | no pixel changed |

## #82 Heads and the text under them

### Rule

**A head is never smaller than the text under it, at any text size.** So the cap of a head role is no fixed number: it is the larger of its own AX3 size
and the size of `body` at that moment. Labels keep their caps: they stand above or beside a value and are not a head. *(Replaced for `subhead`,
`footnoteStrong` and `stat` on 2026-12-25, #327: `system.md` §15.2, "How far text grows in the app".)*

In `Type.kt` (`ui/theme/Type.kt:134-214`): `fun headCap(size, style) = maxOf(ax3(size, style), <size of body now>)`.

| Role | Line | Cap now | Cap |
|---|---|---|---|
| `verdict`, `verdictAct`, `lede`, `ledeTail`, `ledeNarrow`, `ledeNarrowTail`, `answerWord` | :199-205 | AX3 | `headCap` |
| `largeTitle` | :178 | none (60 pt at AX5) | `headCap` |
| `call` | :179 | none | `headCap` |
| `title3` | :182 | none (56 at AX5, larger than the page head) | `headCap` |
| `takeaway` | :184 | none, follows `body` | unchanged |
| `energyHead` | :212 | floor 25, step 3: smaller than its own text (28, step 8) | `energy(20f, 28f, 25f, 680, step = 8f)`: the size of `energyText`, told apart by its weight |
| `subhead`, `footnoteStrong`, `caption`, `button`, `stat`, `dayWord`, `score`, `readout`, `chart`, `tab` | :176-211 | as they are | unchanged |

What it gives on an iPhone (points):

| Role | default | AX1 | AX2 | AX3 | AX4 | AX5 |
|---|---|---|---|---|---|---|
| verdict | 33 | 42.7 | 46.6 | 47.4 | 47.4 | **53** |
| lede (and its tail) | 28 | 38 | 43 | 48 | 48 | **53** |
| largeTitle | 32 | 41.4 | 45.2 | 46 | **47** | **53** |
| answerWord | 25 | 38.6 | 44.3 | 45.5 | **47** | **53** |
| title3 | 22 | 34 | 39 | 40 | **47** | **53** |
| takeaway, body | 17 | 28 | 33 | 40 | 47 | 53 |
| energyHead | 20 | 28 | 31.6 | 36.7 | 36.7 | 36.7 |
| energyText | 17 | 28 | 31.6 | 36.7 | 36.7 | 36.7 |
| subhead (label) | 15 | 25 | 30 | 37 | 37 | 37 |

On an iPad `body` tops out at 56.1; there only `title3`, `largeTitle` and `answerWord` meet it.

- Equal size at AX5 is meant: weight, the narrow cut and `ink` still make the head. A head larger than 53 gives lines of one word.
- The Energie heads: ADR 0035 B11 names the sizes with the switch off (20/17/15), which stay, and "app at least AX1" with it on, which holds. Its
  review note ("Klopt grotendeels" in one line at AX5) gives way: two lines, broken between the words.
- `ui/src/jvmTest/.../theme/MaterialTypographyTest.kt`: "display and label slots stop growing past AX3" splits in two: labels do; heads grow on to
  `body`. New: for AX1 to AX5 and both devices every head role ≥ `body`, `energyHead` ≥ `energyText`. Change the comment in `MaterialMapping` and
  `mobile/README.md:241-244` with it.

**Snapshots:** Herstel page (lede over a panel question) at 393, AX3 and AX5: the head is not smaller than "Hoe …" in the panel. Vandaag 393 AX5: the
verdict breaks between words. Energie day 393 AX1 and AX5: "Klopt grotendeels" not smaller than its line. iPad 834 AX5 Vandaag.

## #88 "›" and "↗" stay with their word

**Ruling:** at every text size a "›" or "↗" at the end of a text is bound to the word before it: no-break space + sign, one measured chunk.
A line may break before the last word, never between the word and its sign. In a path ("Instellingen › Energie") the sign belongs to the word
**before** it, so a line may end on "›" and never start with it.

- Do it once, in the new text layer: every `" ›"` and `" ↗"` in a string (also with two spaces) is shown with `Char(0xA0)`. That covers the dictionary paths
  (`EnergyDict`, `OnboardingDict`, `PlanDict`) without touching the dictionaries, and these places:
  `ui/components/Basics.kt:85`, `ui/screens/today/CoachNoteCard.kt:47`, `ui/screens/today/Pages.kt:493`, `ui/screens/today/TodayScreen.kt:757, 1476`,
  `ui/screens/settings/CoachSettings.kt:479, 613`, `ui/screens/food/FoodAdd.kt:573, 601`, `ui/screens/workouts/WorkoutTemplatePage.kt:146`. In an
  `AnnotatedString` the space may be the first character of the next span (`TodayScreen.kt:1476`): look at the plain text, not per span.
- "↗" as an inline icon: `ui/screens/settings/GarminPages.kt:162-163` and `ui/screens/login/LoginScreen.kt:360` use `append(Char(0xA0))` before
  `appendInlineContent`, and measure the icon with the last word (the precedent is `TextWithGlyph`, `ui/components/GcButtons.kt:104-116`).
- A "›" that stands apart at the right end of a row (`Chevron()`, `V4.kt:264`) is not text at a word: unchanged.
- No longer true: `GcButtons.kt:97-107` (built since).

**Snapshots:** Instellingen › Garmin at 375 AX5: no line starts with "↗". Vandaag at 320 and 375 AX5: no line starts with "›". A unit test on the layer: for
each of the strings above at 200, 303 and 353 no line starts with the sign.

## #81 The tick grows

**Ruling:** at large text the tick is **0.9 × the font size of the text it stands beside**, rounded to a whole point, with **8** between tick and word.
At normal sizes 12 × 12 and the gaps of now.

| Beside | AX1 | AX2 | AX3 | AX4 | AX5 |
|---|---|---|---|---|---|
| footnote ("Opgeslagen", "Vandaag gemeld") | 21 | 24 | 30 | 34 | 40 |
| subheadline | 23 | 27 | 33 | 38 | 44 |
| an answer's label (capped at 40) | 25 | 30 | 36 | 36 | 36 |

- One function, `tickSize(style): Dp`, next to `tickTop` (`ui/screens/today/TodayScreen.kt:1579`); `tickTop(style, tickSize(style))` keeps it centred on the
  first line, also when the text wraps. `ink`, `GcIcons.Check`, as now.
- Places: `TodayScreen.kt:1101, 1258, 1659`; `ui/components/GcChoices.kt:190` (the room reserved for it = tick + 8, for chosen and unchosen, so a tap
  moves nothing), `:256` (the fixed 18) and `:268` (12 in the label).

**Snapshots:** Vandaag, check-in with "Goed" chosen and "✓ Opgeslagen" at 393 AX5 and AX1: tick about as high as the capitals, on the first line; the four answers of a
spot, one chosen: all words start on one edge.

## #89 Steppers are one adjustable control

**Ruling:** VoiceOver meets **one** stop per stepper. Name = the label. Value = the value with its unit. Swipe up or down = one step. The − and + leave
the spoken tree, and stay as visible tap targets of 44 pt or more (56 on Energie).

- Compose 1.12.2 gives the iOS trait as soon as a node has `progressBarRangeInfo` **and** `setProgress`, and speaks `stateDescription` before any percentage
  (compose-multiplatform-core `SemanticConfigurationUtils.ios.kt` :103-107, :176-204; `Accessibility.ios.kt` :426-433). iOS computes its step as `range / steps`,
  so set `steps = (max − min) / step`, at least 1.
- **`setProgress` reads only the direction:** target above the current value = one step up, below = one step down. Never store the target: rounding and a
  changed `steps` rule then cannot give "37.5".
- `stateDescription` always set (value + unit), otherwise iOS says "40%". Keep the two custom actions `stepper.decrease` / `stepper.increase` (Switch Control and
  Voice Control use them). No live region: iOS says the new value itself after a swipe. After a tap on − or + without VoiceOver nothing is spoken.
- **At a limit:** nothing moves, no haptic, the value is said again. The visible − or + behaves as now (hidden or quiet, per stepper).
- `disabled()` while a save runs.

One modifier, `Modifier.stepper(label, value, current, range, step, onStep)`, in `ui/components/GcChoices.kt`. Who uses it:

| Stepper | File | Spoken value | Range, step |
|---|---|---|---|
| Sets · reps · seconds (builder) | `GcStepper`, `GcChoices.kt:443-477`; `ui/screens/settings/WorkoutPages.kt:244, 249` | "3" · "12" · "40" (the label is the unit) | 1–10, 1 · 1–100, 1 · 5–600, 5 · 10–3600, 10 |
| Time of a reminder | `ui/screens/settings/NotificationPages.kt:305` | `NotifyText.spokenTime` | its own bounds |
| Jouw grens (Energie) | `ui/screens/settings/EnergyPages.kt:287-297, 327-334` | `EnergyText.limitSpoken`; name `energy.limit.title` | 5–60, 5. At an end the line under it becomes `energy.limit.edge`, polite, as now |
| Time in Coach settings | `TimeStepper`/`Stepper`, `ui/screens/settings/CoachSettings.kt:955-976` | the time as `NotifyText.spokenTime`; "−"/"+" as spoken names go | 15 minutes, and it wraps (23:45 up is 00:00), so it has no end: range `0f..2f`, current 1, `steps` 2, always |
| Portions | `CountStepper`, `ui/screens/food/PortionParts.kt:81-142` | "4 plakjes" (is already one node: add range and `setProgress`) | 0.5–`Portions.maxCount`, the step of `Portions.step` |
| Servings of a recipe | `ui/screens/food/EntryEditor.kt:273-298` | the number | 0.5–20, 0.5 |
| Strength settings | `ui/screens/strength/StrengthExerciseScreen.kt:~402-425` | "2,5 kg" (`t.kg`) | the draft's own bounds: `canStepDown`/`canStepUp`; no fixed range = `0f..2f`, current 1, `steps` 2 |
| Date (Compose chrome only) | `ui/screens/settings/Forms.kt:266-285` | `dateWords` | as Strength; the app itself shows Apple's date picker |

- **Typing in Portions stays possible:** activating the control (double tap) puts the cursor in the field; the field's own semantics are cleared, otherwise the
  node is announced as a text field.
- Not steppers: the ‹ day › pagers. They keep two buttons.

**Test and check:** a semantics test per stepper: one node, `ProgressBarRangeInfo` + `SetProgress` + state text, no separate − and + node; `setProgress(current + anything)`
moves one step; at the limit the value stays. On the simulator (the lead): Accessibility Inspector shows "Adjustable" on Jouw grens and Portions. No snapshot changes.

## #90 "Slaap & stress" in the switcher

**Ruling:** on an iPhone the three words do not fit the bar. Beside a back button 375 leaves about 239 pt and 393 about 257; the words need 252 in Dutch and 284 in
English. So **on a phone the switcher leaves the navigation bar** and becomes the first thing on the page: the app's own `Segmented`, which gives each word its
width and goes to a second row before it ever cuts one.

- One condition, decided in Swift: `sizeClass == .compact || dynamicTypeSize.isAccessibilitySize || bus.largeText` → no principal item
  (`ios/OpenCoachApp.swift:1499-1517`), the bar shows the page's title (`title(r)`, :1266: Herstel, Slaap & stress, Presteren) and back. Swift tells Kotlin the same
  answer, as it does with its other shell facts, so there are never two switchers or none.
- Compose: `ui/screens/today/DetailV4.kt:144` draws `DomainBar` without a shell. Under the shell with the condition true: the `Segmented` of `DomainBar` alone (:277-279:
  `hug = true`, `minHeight = 32.dp`, 44 cells), without the "‹"; above the eyebrow, 12 under it. A choice replaces the page, back goes where it came from, as now.
- Otherwise (iPad, normal text): the native picker as it is. `maxWidth: 360` gives each word 120; the longest needs 104.
- No fit: `Segmented` wraps. Never "…", never a smaller font.

**Snapshots:** Herstel at 375 and 393 default (one row, "Slaap & stress" whole), 320 default, 393 AX5 (stacked), EN "Sleep & stress" 375. Simulator (the lead): iPhone and iPad
portrait, one switcher each.

## #92 The shell follows contrast and large text

**Ruling:** the shell takes its colours from the same four palettes as the page. High contrast = the system's Increase Contrast **or** "Grote letters en veel
contrast" (`bus.largeText`), as in Compose (`PlatformA11y.withLargeText`).

| Name | Light | Dark | Light, high contrast | Dark, high contrast |
|---|---|---|---|---|
| canvas (`GcColors.bg`) | #F2F5F8 | #0B0E14 | **#EBEFF4** | **#000000** |
| panel (`surface`) | #FFFFFF | #131822 | #FFFFFF | #0E1219 |
| tint, Volt (`accentText`) | #3D5C00 | #CBFF33 | #273A00 | #D6FF5C |

- Kotlin: `ShellBgArgb(dark, highContrast)` and `ShellSurfaceArgb(dark, highContrast)` beside `AccentTextArgb`
  (`mobile/ui/src/iosMain/kotlin/dev/opencoach/mobile/ui/ScreenViewController.kt:549`), from `Colors.kt:73-133`. No hex in Swift any more.
- Swift: `stoneBg` (`ios/OpenCoachApp.swift:88-90`) becomes `shellBg(largeText:)`: a dynamic `UIColor` that reads `userInterfaceStyle` and `accessibilityContrast ==
  .high || largeText`. Used at :185, :290, :1485, :1541 and `ios/OnboardingCover.swift:84`. At :1541 also set it in `updateUIViewController`, so the switch works on an open page.
- Tint (:47-54): the same `|| largeText`, and Volt too goes through `AccentTextArgb` (it accepts VOLT), because the asset does not know the app's switch.
  `ios/FeedbackCapture.swift:89` uses `bus.tint` instead of `Color("AccentColor")`.
- `ModelPickerPage.surface` (`ios/OpenCoachApp.swift:246`, #161816 is from an older design) → `ShellSurfaceArgb`.
- **Assets:** `AccentColor.colorset` is complete: leave it. `LaunchBackground.colorset` gets the two high-contrast values of the canvas row. The launch screen cannot know the
  app's own switch: one frame of difference is accepted.

**Check:** a JVM test that the four values equal `GcColors.bg` of the four palettes (as the existing test of `AccentTextArgb`). Simulator (the lead): Increase Contrast on, dark: no
seam between bar and page; the same with the in-app switch.

---

# Bundle I

## #78 Healing curve: a point stands above its day

**Ruling:** day *d* stands in the middle of its own cell, as its number does: **`x(d) = (d − 0.5) × width / last`** (`ui/screens/journal/SpotPage.kt:341`).

- "Meestal weg" (:344-349): from `(low − 1) × width / last` to `high × width / last`: whole cells. The dashed start line on its left edge.
- The open circle of today uses the same `x`. The four horizontal lines keep the full width.
- The sign of day 1 (6 pt round) then no longer runs out of the plot on the left, nor the last one on the right.

**Snapshots:** spot page, 6 days with a usual range 4 to 6, at 393 default and AX5, and iPad 834. A test: the centre of each `SpotTags.DAY + d` equals `x(d)` within 1 pt.

## #79 The body map and its key look the same

**Ruling:** the key shows what the map paints. The circles stay the sign of a spot everywhere outside the map (Vandaag, spot page, coach).

- `Legend` (`ui/screens/journal/BodyPage.kt:211-240`) and the "Gemarkeerd" list on the same page (:396) draw a **swatch**: a rounded square of 16 (at large text 0.9 × the font
  size of its word, as the tick in #81), radius 4, filled as the figure does it (`ui/screens/journal/BodyFigure.kt:103-117`):
  licht = outline 1.8 `ink`, no fill · matig = `surface`, 45° stripes 1.6 wide every 3.6 `ink`, outline 1.8 · ernstig = full `ink`.
- Use the figure's own `hatch` and its numbers, not a copy, so they cannot differ again. New composable `MapSwatch(severity)` in `BodyFigure.kt`; 8 between swatch and word.
- **The web:** its row (BL-267, issue #210) is still open, so there is no web fix to follow. But the web's key is already painted like its map
  (`frontend/components/body/BodyMap.tsx:135-147`, `body-map.css:319-335`); this ruling is the same idea.

**Snapshots:** Lichaam with a licht, a matig and an ernstig spot at 393 light and dark, default and AX5: map, key and list side by side.

## #80 Lines between the rows of the Vandaag cards

**Ruling (§13.2):** `hair`, 1 pt, inset by the padding **on both sides**, between rows only.

- **Doors card:** true. `GcListItem` draws its line from the inset to the card's right edge (`ui/components/GcLists.kt:152`): end it at `size.width − inset`. The first line hides as now.
  This holds for every grouped list (settings too): one list, one look. The four hand-drawn ones in the same lists go with it:
  `Hairline(Modifier.padding(start = LocalListInset.current))` → `horizontal` in `NotificationPages.kt:219, 295` and `FunctionsPage.kt:151, 175`. At large text the list is flat and the
  inset 0: the line is as wide as the text column.
- **Je lijf:** true. `SpotRows` (`ui/screens/today/TodayScreen.kt:1039-1079`) gets `Hairline(Modifier.padding(horizontal = 16.dp))` above every row but the first, and above the
  "more" row. None after the last, none on top (the card's edge is there). With `rule = true` (`FeelBlock.kt:144`) the dashed rule stays the top one.
- `DoorList` (`ui/components/V4.kt:252`) is right already: unchanged.

**Snapshots:** Vandaag at 393 with two spots and "more", light and dark; doors card with the disclosure closed; Instellingen root at 393.

## #91 The day rail without the grey block

**Ruling:** no fill. In a rail of 16 pt high a grey field looks like a day that was not loaded, or a button. "Meestal weg" becomes a **bracket** above the days it is about.

- `ui/screens/today/TodayScreen.kt:1675-1716`: remove the `surface2` background and the dashed start line.
- Above the cells, over the first to the last usual cell: a line of 1 pt `edge`, with at both ends a stroke of 4 down. 2 between the bracket and the circles. It starts
  and ends 2 inside the outer cells, so for one day it is still 12 wide.
- The words "meestal weg" stand above the bracket (gap 2), chart size `ink2`, one line, never wrapped. Right edges equal; when the words are wider than the rail so far,
  they start at the rail's left edge.
- Circles, the thin day line, today's open circle and "dag N" stay. The line is a figure of its own: hidden from VoiceOver as now.
- The spot page's curve keeps its grey band: there it has height, an axis and a key ("▭ meestal weg").
- The web draws the same grey block (`frontend/components/status/Glyphs.tsx:284`): a row for the web, not for this builder.
  *(2026-12-24, #282: the web draws the bracket too.)*

**Snapshots:** Vandaag at 1194 (iPad landscape), check-in open with a spot on day 3, usual 4 to 6, and one with usual 5 to 5; light and dark.

## #93 iPad tab bar

**Ruling:** no tab may ever hide behind a chevron.

| Window | Bar | Tabs |
|---|---|---|
| Compact (iPhone, narrow Split View) | bottom | at most five; with six Week goes (reached from Gepland on Vandaag). As now |
| Regular, **under 1000 pt** wide (iPad 11" portrait 834, iPad mini portrait 744, Split View, Stage Manager) | top | the same five as compact |
| Regular, 1000 pt and wider (landscape, iPad 13" portrait) | top | all: up to six |

*Checked on the simulator 2026-12-22 (iPad Pro 11", iOS 26.3): six did not fit at 834 (Verloop hid behind the chevron), so the limit went from 800 to 1000, as this ruling said.*

- The sidebar stays what the user opens with the system's button, never the start state. The names and their order do not change; no short forms.
- **Dagboek gets no place of its own in the sidebar** (ADR 0024 §4.4 calls it optional): it is a door on Vandaag and a segment of Verloop, and a sidebar that lists other
  things than the bar makes people look twice.
- Swift: `AppTab.visible(keys, compact:)` (`ios/ShellModel.swift:33-41`) gets `compact || width < 1000` from the caller (`ios/OpenCoachApp.swift:382`); `width` = the window's, from
  `onGeometryChange` on the `TabView` (:393), so Split View and Stage Manager follow. The tab on show is Week when it leaves: `resolved` picks Vandaag, as now.
- Measured from `docs/redesign/shots-after-c2/09-ipad-vandaag-sim.png` (834): five tabs take 514 pt.
- ADR 0034 §1.2 says "regular width shows all six": the lead adds "from 1000 pt".

**Test:** `AppTab.visible` for the three rows. Simulator shots as above; the JVM harness does not draw the bar.

## #94 Own Energie activities in the app

**Ruling:** Instellingen › Energie gets what the web has, with the app's own grammar for a form: a pushed page with Annuleren and Opslaan in the bar. **No new words.**

### The list (in `EnergySettingsBody`, `ui/screens/settings/EnergyPages.kt:255-324`)

Between "medication" and Afspraken. Header: `energy.own.listTitle` + " · " + `energy.own.count` ("Eigen activiteiten · 2 van 5").
The add row's ring is dashed in the app (built so, kept in #313, 2026-12-24): a place that is still free. The web's stays solid.

| State | What it shows |
|---|---|
| Some | a row each, oldest first: a ring of 36 (1 pt `edge`) with the picture at 20 `ink`, 12, the name in `ET.text`, "›". Then the add row: the same ring with "+", `energy.cat.add` |
| None | only the header ("· 0 van 5") and the add row. No sentence, no picture: the row says it |
| Five | the add row goes; under the group `energy.own.limitHere`, `ET.small` `ink2` |
| Loading | the header and nothing under it until the answer; no "0 van 5" that jumps to 3 |
| Reading failed | the page's usual load line with "Opnieuw", in the place of the rows |
| Demo server | works: the server lets a demo user change categories (`DemoReadOnlyFilter`). Were it ever refused (`DEMO_READ_ONLY`): `demo.readOnly` in the place of `energy.saveFailed` |
| Consent withdrawn (409 `ENERGY_CONSENT_REQUIRED`) | the store's existing road: the page falls back to its state without Energie |

Rows ≥ 56 high; large text: the name wraps, the ring stays at the first line. Spoken: "{name}", button.

### The form (new routes `energy-own` and `energy-own:<id>` in `ui/screens/settings/SettingsPages.kt`)

- Bar: Annuleren · **`energy.own.title`** · `energy.save`. Title the same for new and existing. Content: name and the twelve pictures of `OwnCategorySheet`
  (`ui/screens/energy/EnergySheets.kt:151-207`), moved to one shared composable; `energy.own.saveLog` and `energy.own.after` stay in the sheet only.
- Built as the fixed meal's page (`ui/screens/settings/FixedMealPages.kt:104-149`): `FormPage` + a form in `FormRegistry`; Opslaan is always there and says what is missing.
- After saving: back to the list, the row is there or changed, no message. **Making one here does not log it.**

| Answer | What happens |
|---|---|
| no name, `CATEGORY_INVALID` name | `energy.own.error.name` under the field |
| no picture, `CATEGORY_INVALID` icon | `energy.own.error.icon` under the pictures |
| `CATEGORY_EXISTS` | `energy.own.error.exists` under the field |
| `CATEGORY_LIMIT` | `energy.own.limitHere` under the pictures |
| 404 `CATEGORY_NOT_FOUND` (removed on another device) | read the list again and close the page |
| no connection, 5xx, 10 s | `energy.saveFailed`, the page and what was typed stay; read the list again once |

### Delete (only on an existing one)

`SetApartAction(energy.delete, energy.own.delete.note)` at the end of the page (`ui/components/GcButtons.kt:253`). Then the system's confirmation (`rememberConfirmer`, as the fixed meal):
title `energy.delete` + " · " + the name ("Verwijderen · Kleinkinderen", as the web), text `energy.own.delete.note`, button `energy.delete`, `energy.cancel`. Afterwards back to the list; the
row is gone and the add row is back. What was logged keeps its name on the day.

### The rest

- API (`shared/api/OpenCoachApi.kt:330-333` has GET and POST): add `PUT /api/energy/categories/{id}` → 200 with the category and `DELETE …/{id}` → 204 (ADR 0034 :352-356). In
  `EnergyDayStore.kt:249-271` or a store beside it: the answer of a write is the new list; a read that started before a write is dropped; the day's grid uses the same list, so it
  changes at once.
- The grid at five (`EnergySheets.kt:133`): under `energy.log.limit` a Plain button `energy.settingsDoor` that opens Instellingen › Energie. Today the sentence names a page and offers no way there.
- **Differs from the web:** there the block is absent without an own activity, and it has no add row, although the design has one (`docs/design/energy/proposal.md` §6.3.3). The app follows the
  design. A row for the web. *(2026-12-24, #282: the web has the add row and the empty state too.)*

**Snapshots** (393 light and dark, plus AX5 for the first, second and last): settings with two · with none · with five · the form new · the form with both errors · the form of an existing one with
Verwijderen. iPad: settings with two.

---

## Words

None of the fourteen tickets needs a new word. Reused, all in both languages already (`shared/i18n/EnergyDict.kt:85, 149-186, 354, 418-455`):

| Key | NL | EN |
|---|---|---|
| `energy.own.listTitle` · `energy.own.count` | Eigen activiteiten · {n} van 5 | Own activities · {n} of 5 |
| `energy.cat.add` | Eigen activiteit toevoegen | Add your own activity |
| `energy.own.limitHere` | Je hebt 5 eigen activiteiten. Haal er een weg om een nieuwe te maken. | You have 5 own activities. Remove one to make a new one. |
| `energy.own.title` | Eigen activiteit | Own activity |
| `energy.save` · `energy.cancel` · `energy.delete` | Opslaan · Annuleren · Verwijderen | Save · Cancel · Delete |
| `energy.own.delete.note` | Wat je al vastlegde, blijft bewaard. | What you already logged stays saved. |
| `energy.settingsDoor` | Instellingen voor Energie | Energy settings |

## Not for this builder

- Web: the grey block in its day rail (#91), and the add row and empty state of own activities (#94). *(Done 2026-12-24, #282.)*
- The lead: one line in ADR 0034 §1.2 (from 1000 pt, #93), one in ADR 0035 B11 (the head at large text is as large as its text, #82), and the simulator checks of #89, #90, #92 and #93.
