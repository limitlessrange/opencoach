# Dutch glossary (Level 8)

Tone: informal "je", short, plain, natural Dutch (not word for word). Sentence case everywhere, no exclamation marks.
Garmin's own product names stay as Garmin writes them. Garmin activity names are shown as sent. Dates and numbers come from
`Intl` (`nl-NL`: `22 nov`, `7,5 km`); never build them by hand. Dutch runs ~15-30% longer: shorten, do not shrink the design.

| English | Dutch | Note |
|---|---|---|
| Today / Days / Workouts / What works / Settings | Vandaag / Dagen / Trainingen / Wat werkt / Instellingen | tab bar |
| Body Battery | Body Battery | Garmin name, stays |
| HRV | HRV | stays; "hartslagvariabiliteit" only where a first explanation is needed |
| Resting heart rate | Rusthartslag | |
| Sleep / sleep score | Slaap / slaapscore | |
| Sleep (the period slept; D81) | slaap / je laatste slaap / korte slaap | the sleep itself: "Komt met je slaap", "Je sliep kort.", "HRV van je laatste slaap"; the newest reading is "vandaag" (an earlier one "die dag": Garmin files a sleep under its wake-up date, so it is true after a day sleep too); counts are "dagen" ("14 dagen", "per dag", "Je normaal (28 dagen)"); the coming sleep is the label "Slaap" ("Je horloge zegt: 7 u 50 nodig"). **"Nacht" only for clock time** (none in the UI today); never "vannacht", "afgelopen nacht", "korte nacht", "{n} nachten" |
| Stress | Stress | |
| Steps | Stappen | |
| Readiness | Gereedheid | "Garmin-gereedheid" only if both appear together |
| Recovery | Herstel | |
| Training load | Trainingsbelasting; short: belasting | |
| Training effect (aerobic / anaerobic) | Trainingseffect (aeroob / anaeroob) | |
| VO2 max | VO2 max | stays |
| Average / usual | Gemiddeld / normaal ("je normale ...") | "7-daggemiddelde" |
| Average (chart label; D81) | gem. | **in chart labels only**, before the name and number: "gem. verbrand 2.560", "gem. 84,2 kg"; EN "avg."; prose and keys say "gemiddeld" / "(gemiddelde)"; a day value (intake dot, target dash) gets no prefix |
| above / below | boven / onder | "5 bpm boven je 7-daggemiddelde" |
| Good to go / Normal day / Easy day / Rest day | Goed om te gaan / Gewone dag / Rustige dag / Rustdag | callShort |
| A good day to train hard. | Een goede dag om hard te trainen. | |
| Train as planned. | Train zoals gepland. | |
| Move today, but keep it easy. | Beweeg vandaag, maar hou het rustig. | |
| Take a rest day. | Neem een rustdag. | |
| Check-in | Check-in | noun; "inchecken" verb |
| Journal | Dagboek | |
| Pain / sore / stiff | Pijn / spierpijn / stijf | "Je knie doet pijn", "Je kuit is stijf" |
| Body (part) | Lichaam / lichaamsdeel | |
| Insights / pattern | Inzicht / patroon | |
| Sync / synced | Synchroniseren / gesynchroniseerd | |
| Connect Garmin / key | Garmin koppelen / sleutel | |
| Save / Cancel / Delete / Edit | Opslaan / Annuleren / Verwijderen / Aanpassen | |
| Loading / Try again | Laden / Probeer opnieuw | |
| No data | Geen gegevens | "Nog geen gegevens" when still to come |
| No value (spoken where a row of Energie draws the dash; #374) | geen waarde | screen reader only; says nothing about the cause. "Niet gemeten" only when the watch really did not measure |
| Language | Taal | Settings: "Nederlands" / "English" |
| Workout / session (workouts area) | Training / sessie | detail page "Samenvatting", compare table "Sessie" |
| Running / Strength / Ride (chips) | Lopen / Kracht / Fietsen | short chip names; long names Hardlopen / Krachttraining / Fietsen |
| Pace (run and walk types; D84) | tempo | "5:45 /km" (minutes:seconds per km); spoken "tempo 5:45 per kilometer"; never "snelheid" for a pace and never km/u in the list |
| Times per week (Verloop sport line; D84) | {n} keer | "Hardlopen 3 keer · 21,4 km · belasting 312"; never "3×" or "sessies" |
| Move (a planned session; ADR 0021 R44, D85) | Verplaats naar… | the action; the card title "Verplaatsen?"; the status word stays "Verplaatst" |
| The mornings after | De ochtenden erna | "Voor de training" for the readiness before |
| Time in zones / zone | Tijd per zone / zone | "Streeplijnen" = dashed lines |
| Typical (compare) | Normaal | as in "je normale ..." |
| Streams / Backfill / Coverage | Streams / Aanvulling / Bereik | settings data tables |
| Sync running / idle | Synchronisatie bezig / inactief | |
| Call (today's call) | Advies | "Advies voor vandaag", "Geen advies vandaag", "Nog geen advies" |
| Strain sign / good sign | Teken van belasting / goed teken | neutral words, colour never carries it |
| Readiness bands Ready / Moderate / Take it easy | Gereed / Matig / Rustig aan | |
| Sleep need (usually) | Slaapbehoefte (normaal) | |
| So far today | Vandaag tot nu toe | running totals |
| Your morning | Jouw ochtend | check-in section on Day details |
| Intensity minutes | Intensiteitsminuten | |
| Spot (marked body place) / Marked | Plek / Gemarkeerd | "3 plekken gemarkeerd" |
| Sore spot (the check-in's link; BL-264) | zere plek | EN "sore spot"; "Nog 2 zere plekken"; only where nothing near it says the spots hurt, elsewhere "plek" |
| New spot (Vandaag entry; D81, BL-265) | Er doet iets pijn | EN "Something hurts"; a row of the check-in card, sub "Een nieuwe plek, ook stijf of met spierpijn"; never "Mijn … doet pijn" or a pointer to another tab |
| Today's call (advice) | Het advies van vandaag | Today screen notes |
| Body log | Lichaamslog | "Wat je lichaamslog laat zien" |
| Left / right + body part | linkerknie, rechter voorste schouder | one-word parts join ("linkerknie"), longer ones do not |
| Better / Same / Worse / Gone | Beter / Zelfde / Slechter / Weg | check-in answers |
| Mild / Moderate / Bad | Licht / Matig / Ernstig | severity |
| Physio | Fysio | "ga naar een fysio of huisarts" |

## Kracht (ADR 0015; same rule in `frontend/lib/i18n/nl/strength.ts` and the app's `StrengthDict.kt`)

| English | Dutch | Note |
|---|---|---|
| Strength (page, door) | Kracht | "Kracht: 2 voorstellen" on Vandaag |
| Exercise names (Dumbbell bench press, Goblet squat, Pull-up, Lateral raise) | **stay English**, sentence case, the same table as EN | as in Garmin's exercise library; never half translated ("Dumbbell zijwaarts heffen", "Bankdrukken" next to "Dumbbell bench press") |
| A recorded session | training / trainingen | as the Trainingen tab; never "sessie" on Kracht |
| The planned Garmin workout | workout / Garmin-workout | Garmin's own word; you edit it "in Garmin Connect" |
| A piece of advice / suggestion | voorstel / voorstellen | "Advies" is Vandaag's call; "voorstel open" |
| Reps / sets / step up | herhalingen / sets / stap omhoog | Garmin NL words; notation "3 × 12", "18 kg × 12, 12, 12" |
| Minimum / target reps | Herhalingen: minimaal / Herhalingen: doel | sheet: "Minimaal" / "Doel" under the title "Herhalingen en sets" |
| Bodyweight | Eigen gewicht | instead of a dash |
| Done / Dismiss | Gedaan / Negeren | buttons are infinitives (Opslaan, Annuleren, Negeren) |
| Go heavier next time | Volgende keer zwaarder | ADD_WEIGHT head |
| Update 'X' | Werk ‘X’ bij | UPDATE_WORKOUT head, curly quotes |
| Estimated one-rep max (e1RM; ADR 0015 K14, D86) | geschat max | "geschat max 92,5 kg"; explained once on the exercise page ("wat je volgens je beste set één keer zou kunnen tillen"); never "e1RM" or "1RM" in the UI (jargon, and "1RM" reads as a measured max) |
| Pin / pinned (ADR 0015 K15) | Vastzetten / Vastgezet | "Vastzetten bovenaan Kracht"; undo is "losmaken" ("Maak er eerst een los"); never "pinnen" or "favoriet" |

## Oefeningen (ADR 0016; exercise steps in `tools/library/curation.json` `nl`, and the pain-aware coach copy)

Steps are plain instructions, "je", one action per sentence where possible. Never alarming or medical words in steps
("blessure", "letsel", "diagnose", "behandeling"); the physio line is the only medical sentence (ADR 0016 P1).
Soften "as far as possible" in STRETCH/MOBILITY steps to "zo ver als prettig voelt"; strength steps keep "zo ver als je kunt".

| English | Dutch | Note |
|---|---|---|
| Exercise names (Child's Pose, Hamstring Stretch, Inchworm) | **stay English** | as on Kracht; never translate in steps either ("zoals bij een reverse fly", "alsof je een shoulder press gaat doen") |
| Stretch (noun) / to stretch | rek / rekken | "tot je een rek in je kuit voelt", "Wil je meer rek, ...". Never "stretch"/"stretchen" in Dutch copy |
| Hold for 10–20 seconds | Hou de rek 10 tot 20 seconden vast | "hou", never "houd"; strength: "hou de spanning ... vast"; rolling: "blijf ... zo liggen" |
| Starting position | startpositie | "Dit is je startpositie." Never "beginpositie", "beginhouding", "beginpunt" |
| Repeat for the recommended reps | Herhaal tot je set klaar is | mobility drills: "Herhaal een paar keer." Never "het aantal keer dat je wilt doen" |
| Foam roll / foam roller / SMR | foamroller; rollen | one word; "rol over je bovenbeen" |
| Exercise ball / stability ball | fitnessbal | not "exercise ball" or "Swiss ball" in steps |
| Band / resistance band | band | "weerstandsband" only where a band could be mistaken for a strap; strap/belt = riem |
| Pull-up bar / pulley / cable machine | optrekstang / kabel (hoge kabel, lage kabel) | never "katrol" |
| Rack (squat rack) | squatrek | never bare "rek" (that word is the stretch) |
| On hands and knees / push-up position | op handen en knieën / push-uphouding | |
| Lats | brede rugspier(en) | as the body map's plain name; hamstring, biceps, triceps stay |
| Tight (muscle) / stay tight (brace) | stijf / hou je romp gespannen | as "Pain / sore / stiff"; "strak" only for a band ("de band staat strak") |
| Roles STRETCH / MOBILITY / STRENGTH | Rekken / Losmaken / Kracht | row labels; "Sterker maken" heads the recurring strength list (ADR 0016 §7) |
| Mode lines STRETCH / GENTLE / REST | Rek en beweeg dit gebied / Rustig bewegen, niets forceren / Laat dit rusten | ADR 0016 §7 |
| Physio line | Laat het nakijken als het blijft | the only medical sentence; "ga naar een fysio of huisarts" when a second sentence is needed |
| Done (exercise) | Gedaan | as on Kracht; mark: "gedaan" |
| Hold (strength advice, HOLD) | Blijf op 30 kg: onderrug is gevoelig | "gevoelig", never "geblesseerd" or "pijnlijk" |
| Muscle groups (library: 17 codes) | the body map's names, lower case in a line: buikspieren, zijkant heup, lies, biceps, kuiten, borst, onderarmen, billen, hamstrings, zijkant rug, onderrug, bovenrug, nek, quads, schouders, bovenkant schouders, triceps | design review 2026-11-23: one table on web and app (`lib/i18n/*/coach.ts`, `BodyCoachDict.kt`); the line reads "Hamstrings · ook kuiten". So "Bovenrug" on a spot meets "bovenrug" on the exercise |
| Equipment (library codes) | Eigen gewicht (body only), Band, Kabel, Dumbbell, Kettlebell, Fitnessbal, Foamroller, Zie de stappen (other) | `null` = **no line** (upstream "not stated", not "nothing needed": Hamstring Stretch needs a riem); never "Zonder materiaal", never "Overig" |
| Held weights on the spot page | Kracht: voor nu niet zwaarder · "Romanian deadlift 30 kg · Goblet squat 16 kg" › | ONE row to Kracht, however many are held; no break between number and "kg" |
| Voor je lichaam row, line 2 | Rek en beweeg · 3 oefeningen / Rustig bewegen · 2 oefeningen / Laat rusten | the part name has line 1 to itself; REST has no count |
| HOLD evidence / Vandaag preview | Laatst 3 × 12 met 30 kg / Romanian deadlift: blijf op 30 kg | not "gehaald": a hold is not a target to celebrate; one colon per line |
| Gedaan (exercise) as a toggle | Gedaan / ✓ Gedaan | tapping a done mark takes it back (it writes the journal); EN Done / ✓ Done |
| Section aside | algemene oefeningen | under "Wat helpt" on both clients (P1: general information, not treatment) |

## Fitter of voorzichtig (ADR 0020; design review 2026-11-24, decisions D27–D32)

Associations in your own data, never a medical claim: say which way the numbers point, not what is wrong. WATCH caps the
day at Gewone dag, so it never says "rust" (that word is Rustdag). The user's own term is "pas op jezelf".

| English | Dutch | Note |
|---|---|---|
| Weekly verdict | weekoordeel | the one weekly sentence; in lines "Weekoordeel: 41 van 56 dagen.", spoken "Weekoordeel: fitter". Never "weekscore", "weekrapport", "status" |
| Page title | Fitter of voorzichtig | EN "Fitter or careful"; the page, the door, the spoken Today row |
| Getting fitter / steady / careful (the week's word) | fitter / op peil / voorzichtig | Verloop and the 8-week list. **Never "stabiel"**: "je conditie is stabiel" is a hospital-report sentence |
| You're getting fitter. / holding steady. / Watch yourself this week. | Je wordt fitter. / Je conditie blijft op peil. / Pas deze week op jezelf. | the three sentences; "pas op jezelf" is warm ("take care"), never "let op!" or "waarschuwing" |
| Early warning (rolling 7 days) | Je laatste 7 dagen: pas op jezelf. | names its own window; never "deze week vraagt om rust" |
| Calls for rest (draft) | — | **not used** for WATCH, its signals or the hold; use "pas op jezelf" or "voorzichtig" |
| Toward fitter / toward careful / neutral | richting fitter / richting voorzichtig / neutraal | push word per evidence row; one row leans, it does not decide ("wijst op" claimed too much) |
| Holds back fitter | houdt fitter tegen | VO2 max down or fitness age up: blocks FITTER without pushing careful |
| In your favour / against you | in je voordeel / in je nadeel | the key for the + and − marks (basketball's plus-minus) |
| Load ratio (acute 7 d / chronic 28 d weekly) | {n}× je gemiddelde week | "1,42× je gemiddelde week, telt boven 1,3×". **Never** "ratio", "acute/chronische belasting", "ACWR", "verhouding" |
| Recovered mornings | herstelde ochtenden | label "Herstelde ochtenden"; line "3 van 7 ochtenden hersteld" (as Verloop) |
| Fitness age | Fitnessleeftijd | Garmin's own NL name ("Garmin fitnessleeftijd"); "38,5 jaar". Not "Fitheidsleeftijd" (Alle cijfers still says it: fix) |
| 4-week means (RHR, HRV) | gemiddeld 51,4 bpm over 4 weken, de 4 weken ervoor 49,6 | not "4 weken eerder": these are means of two windows |
| 12-week change (VO2 max, fitness age) | van 46,1 naar 47,2 in 12 weken | story order; avoids "47,2, 12 weken" (decimal comma next to a list comma) |
| Signals in a sentence | hogere VO2 max, lagere fitnessleeftijd, lagere / hogere rusthartslag, hogere / lagere HRV, veel belasting, weinig herstelde ochtenden | the fact, not the name: "Vooral door veel belasting en hogere rusthartslag." HRV and VO2 max keep their case |
| Last week / last 7 days (range) | Vorige week · 16 – 22 nov / Laatste 7 dagen · 19 – 25 nov | dates from `Intl`, as Verloop |
| A direction, not an explanation | een richting, geen verklaring | the page's one disclaimer; never "geen diagnose" or "geen medisch advies" |
| Hold for the week | Blijf op 30 kg: pas deze week op jezelf | as the PART hold ("Blijf op 30 kg: onderrug is gevoelig") |
| In progress (current week, no word yet) | loopt nog | a past week without a word is "—" (spoken "geen weekoordeel") |

## Week en coach (ADR 0021; design sign-off 2026-11-29, decisions D33–D48)

A plan you can change, from a coach that explains itself. Plain words, no tech: the coach is "de coach" (hij / hem),
the model behind it is "taalmodel" only where consent or setup needs it. Never "AI", "KI", "LLM", "chatbot", "slim"
or sparkle language. "Voorstel" keeps its Kracht meaning: something suggested that you accept or not.

| English | Dutch | Note |
|---|---|---|
| Week (tab) / Your week | Week / Je week | tab label / document and screen title |
| This week / Next week | Deze week / Volgende week | the week switch; ISO week number in lines: "Week 49 · 30 nov – 6 dec" (Dutch use week numbers) |
| Week plan / plan | weekplan / plan | "Maak een weekplan", "Je plan voor 30 nov – 6 dec". Never "schema", "trainingsschema" or "agenda" (agenda = calendar) |
| Draft (plan) | voorstel | "Voorstel voor 30 nov – 6 dec", "Nieuw voorstel voor …"; accept "Neem dit plan", discard "Gooi weg" |
| Proposal (change to one item) | voorstel | title "De coach stelt voor"; rule-made: "Voorstel voor je plan" (never voiced as the coach); "Pas het plan aan" / "Hou het plan" (hou, never houd) |
| instead of | in plaats van | "in plaats van Zwaar · 90 min": only the values that change |
| Intensity (form label) | Zwaarte | values Rust / Rustig / Gewoon / Zwaar; never "intensiteit", "licht/matig" or "hard" |
| Fixed session | vaste training | profile list "Vaste trainingen"; line suffix "· vaste training" |
| Planned / Done / Skipped / Moved | Gepland / Gedaan / Overgeslagen / Verplaatst | track and labels; in a running line lower case: "✓ gedaan", "overgeslagen", "verplaatst" |
| Not eaten (a planned or fixed meal; ADR 0022 F35) | Niet gegeten | food only; never "overgeslagen" or "skip"; put back = "Terugzetten" |
| Made easier / moved (guardrail) | Rustiger gemaakt voor je herstel / … : pas deze week op jezelf / … voor een plek in je lichaam / Verschoven naar een vrij moment | one line per cause; never "aangepast door regels", never a guardrail id |
| Busy / free time | bezet / vrije tijd, vrij moment | "Hele dag bezet", spoken "Bezet 09:00 tot 17:30"; never show or invent event titles |
| Calendar / calendar link | agenda / agendalink, geheime iCal-link | "Agenda's" (heading), help line explains ".ics"; never "ICS-feed" in a heading |
| Integration(s) / link / unlink | Koppeling(en) / koppelen / ontkoppelen | "Mealie koppelen", "Mealie ontkoppelen" (as "Garmin koppelen") |
| API token | API-token, token | "Token vervangen" (as "Sleutel vervangen"); "We tonen hem nooit." |
| Recipe / serving / meal | recept / portie, porties / maaltijd | slots Ontbijt / Lunch / Avondeten / Tussendoor; "Avondeten · Linzensoep · 2 porties" |
| Coach chat | gesprek met je coach | screen title "Coach"; you = "Jij"; "De coach denkt na…" |
| Intake | kennismaken | "De coach leert je eerst kennen."; never "intake" or "onboarding" in copy |
| What the coach knows about you (profile) | Wat de coach van je weet | not "profiel"; fields Wat je wilt bereiken (D81; was "Doel"), Streefgewicht, Trainingen per week, Vaste trainingen, Vroegst om, Uiterlijk klaar om, Ruimte rond afspraken, Maaltijden in je plan, Liever niet eten, Verder nog |
| Turn on / off the coach | Coach aanzetten / Zet aan / Uit | consent labels "Gaat mee" / "Nooit"; "Er gaat niets meer naar {provider}." |
| Language model (consent, setup) | taalmodel | "Er is nog geen taalmodel ingesteld op deze server." |
| Without the coach (fallback) | zonder coach | "Gemaakt zonder coach, want die staat uit."; the plan itself: "Je vaste trainingen, aangevuld met wat je meestal doet." |
| Weight / weigh-in / goal weight | Gewicht / weegmoment / streefgewicht | "84,2 kg · gewogen 28 nov", "Je gewicht daalt: 0,4 kg per week.", "Nog 4,5 kg tot 80 kg.", "Je zit op je streefgewicht van 80 kg."; a bare "doel" only on the Gewicht chart's line ("doel 80"; D81); no valence words ("goed", "helaas") |

## Eten en dagdoel (ADR 0022; design sign-off 2026-11-29, decisions D53–D65)

Numbers you can steer by, never a verdict. Every estimate is called a "schatting" (expenditure, the coach's items,
the target). No medical words ("dieet", "calorietekort" in headings, "gezond", "voorschrift" except to deny it), no
praise or blame ("goed bezig", "te veel", "helaas"), no streaks. Units after numbers with a no-break space.

| English | Dutch | Note |
|---|---|---|
| Food (page, Vandaag row) | Eten | page eyebrow "Eten · vandaag"; never "Voeding", "Dagboek" (that is the journal tab) or "Logboek" |
| Daily target | dagdoel | page title "Dagdoel"; "Op je dagdoel", chart key "dagdoel"; a bare "doel" **only in the same phrase as a kcal number** ("Doel 2.250 kcal", "190 kcal boven je doel"; D81); never "budget", "limiet". Kept: Eiwitdoel, koolhydratendoel, Garmin's step goals, the strength "Doel", "je doelen" |
| Calories / kcal | calorieën / kcal | "kcal" after a number ("820 kcal"); "calorieën" in prose and field labels ("Calorieën (kcal)") |
| Expenditure (TDEE) | verbruik | "Je verbruik", "op basis van je verbruik in Garmin"; never "TDEE", "energieverbruik" in headings |
| Resting expenditure (BMR) | rustverbruik | only in the floor rule; never "BMR" |
| Protein / carbs / fat | eiwit / koolhydraten / vet | lower case in a line ("koolhydraten 150 g"); field labels "Eiwit (g)"; never "macro's" in a heading |
| Left (kcal) / to go (protein) | nog … kcal / nog … g eiwit | "Nog 820 kcal · nog 48 g eiwit"; protein met: "genoeg eiwit" (not "gehaald") |
| Over target | … kcal boven je doel | a number, no valence ("190 kcal boven je doel") |
| Log (verb) / logged | bijhouden / bijgehouden | "Niets bijgehouden", "Niet alles bijgehouden"; never "loggen", "tracken" |
| Complete day (adaptive rule) | volledige dag / volledig bijgehouden | "22 volledig bijgehouden dagen" |
| Add / added | toevoegen / toegevoegd | button "Eten toevoegen"; line "Havermout toegevoegd bij ontbijt." (slot lower case in a sentence) |
| Ate (planned meal, one tap) | Gegeten | outline capsule on a planned meal |
| Methods | Gepland / Zoeken / Beschrijven / Snel | the add switch; "Snel invoeren" as a verb |
| Estimate (the coach's) | schatting / schatten | "Schatting van de coach", "De coach schat in…", button "Schat in" |
| Choose which product an estimated item is | Kies product / Ander product | "Kies product" while nobody has answered ("Meerdere producten gevonden", "1 mogelijk product gevonden"), after that "Ander product"; EN "Choose product" / "Change product" |
| Item (of an estimate; a Garmin food item) | onderdeel / onderdelen | "3 onderdelen toevoegen", "1 verborgen onderdeel"; never "item" |
| Amount / serving | hoeveelheid / portie, porties | "1 portie = 1 bakje (150 g)" (OFF's label as sent) |
| Meal (slot picker) | maaltijd | label "Maaltijd"; slots Ontbijt / Lunch / Avondeten / Tussendoor |
| Barcode / scan | barcode / scannen | "Scan barcode", "Zoek een product of typ een barcode" |
| Recently added | Eerder toegevoegd | list before a search |
| Open Food Facts | Open Food Facts | name as written; "Productgegevens: Open Food Facts (ODbL)"; "de Open Food Facts-gemeenschap" |
| Hide / show (Garmin item) | Verbergen / Tonen | "1 verborgen onderdeel" |
| Floor | ondergrens | "Lager dan je ondergrens gaat je dagdoel nooit" (D81) |
| Pace (kg per week) | afvaltempo / tempo | profile "Afvaltempo"; "0,5 kg per week"; pace 0 "Gewicht vasthouden"; door "Tempo aanpassen" |
| Not a prescription | een schatting om op te sturen, geen voorschrift | the target page's one disclaimer; never "geen medisch advies" |

## Agenda's op je telefoon (ADR 0023; design sign-off 2026-11-29, decisions D67–D70)

| English | Dutch | Note |
|---|---|---|
| Calendars on this iPhone / iPad | Agenda's op deze iPhone / iPad | section head; another device's row "Agenda's op je iPad" (the model as sent, never a device name) |
| Use / stop using (device calendars) | Agenda's gebruiken / Niet meer gebruiken | never "koppelen" (no link or key is involved) and never "verwijderen" in a confirm: "Er verdwijnt niets uit je agenda." |
| Device | apparaat, apparaten | only where the model cannot be named ("op dit apparaat", "van drie apparaten") |
| Apple Calendar | Apple Agenda | Apple's Dutch name for the app |
| iOS access choice | ‘Volledige toegang’ | the exact iOS words, curly quotes; the button is "Toegang geven", never "Toestaan" |
| Update (push) / updated | bijwerken / bijgewerkt {time} | the feed's words and time format; never "synchroniseren" or "verversen" here |
| Busy (all-day event setting) | ‘Bezet’ | iOS's value; "telt alleen mee als hij op ‘Bezet’ staat" |
| Notification | melding, meldingen | never "notificatie" or "pushbericht" (ADR 0031) |
| Quiet hours | stille uren | |
| Home Screen | beginscherm | iOS's word: "Zet op beginscherm" |
| Push service | meldingendienst | Apple's, Google's or Mozilla's server that delivers a push |

## Functies, de eerste keer en zonder Garmin (ADR 0033; design sign-off 2026-12-05, decisions D92–D94)

The app's own voice, as a short form: never "onboarding", "intake", "wizard", "tour", "setup" or "profiel aanmaken" in
copy, never a welcome that celebrates. A person without a Garmin is told plainly what needs one; nothing they cannot fill
is shown empty.

| English | Dutch | Note |
|---|---|---|
| Function (a part of the app you switch on or off) | functie / functies | the owner's word; Weekplan, Eten, Gewicht (and the coach through its consent); settings row and page "Functies", value "3 van 4 aan"; in a sentence "Instellingen › Functies". Never "module", "feature", "onderdeel" (that is an item of a meal) or "app-deel". The step itself asks in plain words: "Wat wil je gebruiken?" |
| On / off (a function) | Aan / Uit; staat aan / staat uit | "Eten staat uit. De tab Eten verdwijnt."; the consequence line starts "Uit: …" and names the price; never "ingeschakeld", "uitgeschakeld", "actief", "gedeactiveerd" |
| Turned off (consent row) | Staat uit | the label between "Gaat mee" and "Nooit" on the coach's consent card |
| Welcome / step | Welkom / Stap 1 van 3 | "Stap 2 van 3 · Functies" as a caption, spoken "Stap 2 van 3, Functies."; never "stap 2/3" or a progress word |
| Without a Garmin | zonder Garmin | the top line "Zaterdag 5 december · Zonder Garmin", "Verder zonder Garmin"; never "geen horloge", and never "je horloge" in anything a person without a Garmin reads |
| Enter (a weight, a training) / entered by you | invoeren / zelf ingevoerd | "Gewicht invoeren", "Training invoeren"; marker "Zelf ingevoerd" (header) / "zelf ingevoerd" (in a line). Food stays "bijhouden" (never "invoeren" for food) |
| Just tick it off | Alleen afvinken | a planned session marked done without entering a training |
| Starting target | startdoel | the dagdoel estimated from height, age and weight until it can learn ("Je startdoel", "Startdoel instellen"); a compound of dagdoel, never a bare "doel" (D81) |
