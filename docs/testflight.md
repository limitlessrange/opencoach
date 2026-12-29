# Test builds: what the testers were told

One entry per build on TestFlight, the newest on top. The skill `testflight` writes it and reads the top heading to know what is new since then:
`## <version> (<build>), <date>, <commit>`. The blocks go as they are into "What to Test" in App Store Connect (plain text, at most 4000
characters per language).

## 0.2.0 (2989), 2026-12-28, 6898176fb

New since build 2874: all of NEW. The first five lines need a server newer than release 0.2.0 (`:edge`) of 2026-12-29 or later. Seen in the simulator, not on a phone:
Terugkijken and Iets kleins.

```text
Bedankt voor het testen van OpenCoach!

NIEUW (de eerste vijf regels werken alleen als je server is bijgewerkt op 29 december of later)
- Terugkijken: onderaan bij Energie zie je zeven dagen naast elkaar in één grote grafiek, met eronder wat je hebt ingevuld. Daaronder staan twaalf weken in vier kleine grafieken.
- Vooruitkijken: lijken je dagen op elkaar, dan zegt Energie wanneer je waarschijnlijk onder jouw grens komt.
- Iets kleins, als je wilt: vul je bij Lichaam, gevoel en hoofd iets heel laags in, dan zie je soms iets kleins om te doen. Het hoeft niet, en je kunt het uitzetten.
- Je horloge en wat jij invulde: bij "Wat je ziet in je gegevens" komt nu ook te staan of je antwoorden samenhangen met je slaap, energie en stress. Dat begint na 30 dagen invullen.
- "Laagste vandaag" bij Energie heet nu "Laagste vanaf 8 uur 's ochtends", want de nacht telt niet mee.
- "Wat werkt voor jou" noemt geen getal meer als een verschil niet duidelijk is.

GRAAG TESTEN
- Ga naar Energie en tik op "Terugkijken: 7 dagen en 12 weken". Kun je de grote grafiek goed lezen, ook met grote letters? Ga met "Eerder" een week terug.
- Kijk een paar dagen overdag bij Energie. Zie je de zin "Als je dag gaat zoals gewoonlijk ..."? Klopte de tijd?
- Vul de negen zinnen en de vraag in. Is een cijfer 25 of lager, zie je dan iets kleins? Probeer "Liever iets anders" en "Niet nu".
- Zet bij Instellingen > Energie "Iets kleins bij een laag cijfer" uit en weer aan.
- Gebruik je VoiceOver? Kijk voor 8 uur 's ochtends bij Cijfers van vandaag. Hoor je bij de laagste "geen waarde"?
- Gebruik je VoiceOver? Tik in Terugkijken op "Eerder". Hoor je welke dagen je daarna ziet?

IETS GEVONDEN?
Ga in de app naar Instellingen > Feedback geven. Vertel wat je deed en wat er gebeurde. Een screenshot helpt, maar let op: daar kunnen gezondheidsgegevens op staan.
```

```text
Thank you for testing OpenCoach!

NEW (the first five lines only work when your server was updated on 29 December or later)
- Looking back: at the bottom of Energy you see seven days side by side in one large chart, with what you filled in below it. Under that are twelve weeks in four small charts.
- Looking ahead: when your days are alike, Energy says when you will probably drop below your limit.
- Something small, if you like: when you fill in something very low in Body, feeling and mind, you sometimes see something small to do. You don't have to, and you can turn it off.
- Your watch and what you filled in: "What you see in your data" will now also say if your answers go together with your sleep, energy and stress. That starts after 30 days of filling in.
- "Lowest today" in Energy is now called "Lowest from 8 in the morning", because the night does not count.
- "What works for you" no longer gives a number when a difference is not clear.

PLEASE TEST
- Go to Energy and tap "Looking back: 7 days and 12 weeks". Can you read the large chart well, also with large text? Go back a week with "Earlier".
- Look at Energy during the day for a few days. Do you see the sentence "If your day goes as usual ..."? Was the time right?
- Fill in the nine sentences and the question. Is a score 25 or lower, do you then see something small? Try "Show me something else" and "Not now".
- In Settings > Energy, turn "Something small at a low score" off and on again.
- Do you use VoiceOver? Look at Today's numbers before 8 in the morning. Do you hear "no value" at the lowest?
- Do you use VoiceOver? Tap "Earlier" in Looking back. Do you hear which days you see after that?

FOUND SOMETHING?
In the app, go to Settings > Send feedback. Tell us what you did and what happened. A screenshot helps, but keep in mind that it can show health data.
```

## 0.2.0 (2874), 2026-12-28, 4eecbbe71

New since build 2866: only the words of the check (nine sentences again, ADR 0035 §11.17). The text also holds what was new in 2866, which was the newest build
for a few hours. The first four lines under NEW need a server newer than release 0.2.0 (`:edge`), the evening reminder one of 2026-12-28 or later. Seen in the
simulator, not on a phone: the reminder and the questions in the energy chart.

```text
Bedankt voor het testen van OpenCoach!

NIEUW (de eerste vier regels werken alleen als je server nieuwer is dan versie 0.2.0)
- Wil je 's avonds een herinnering om je dag in te vullen bij Energie? Dan krijg je rond 20:00 een melding, alleen op dagen dat je nog niets hebt ingevuld.
- Vragen bij opvallende momenten: een stipje met een vraagteken in je energiegrafiek. Tik erop en zeg wat je deed.
- Hulp bij plannen: elke zondag een voorstel voor je week op Vandaag. Jij beslist of je het neemt.
- "Wat je ziet in je gegevens" bij Energie toont alleen nog verbanden die waarschijnlijk geen toeval zijn, en zegt het in gewonere woorden.
- Lichaam, gevoel en hoofd bij Energie: negen korte zinnen en één vraag, zoals je gewend was. Versie 2866 noemde er drie, dat is teruggedraaid.
- Een bericht van je coach op Vandaag verdwijnt niet meer als het binnenkomt terwijl je scrolt.

GRAAG TESTEN
- Ga naar Energie en vul de negen zinnen en de vraag in. Zijn de zinnen duidelijk, en kloppen de scores met hoe je je voelde?
- Kies "Ja, graag" bij de vraag over de herinnering. Vul een dag niets in. Komt de melding rond 20:00, en opent een tik erop meteen de eerste zin?
- Zet "Vragen over je dag" weer uit bij Instellingen > Meldingen. Is de regel over de herinnering bij Energie daarna weg?
- Zie je een stipje met een vraagteken in je energiegrafiek? Tik erop en geef antwoord. Staat het moment daarna op de goede tijd?
- Zet Hulp bij plannen aan bij Instellingen > Functies. Komt er zondag rond 18:00 een weekvoorstel op Vandaag? Probeer ook "Niet deze week" en "Toch bekijken".
- Gebruik je VoiceOver? Kies bij de vraag over de herinnering "Nee". Gaat VoiceOver verder op een logische plek? En hoor je het als opslaan niet lukt, bijvoorbeeld in de vliegtuigstand?

IETS GEVONDEN?
Ga in de app naar Instellingen > Feedback geven. Vertel wat je deed en wat er gebeurde. Een screenshot helpt, maar let op: daar kunnen gezondheidsgegevens op staan.
```

```text
Thank you for testing OpenCoach!

NEW (the first four lines only work when your server is newer than version 0.2.0)
- Would you like an evening reminder to fill in your day in Energy? You then get a notification around 20:00, only on days when you have not filled in anything.
- Questions about moments that stand out: a small dot with a question mark in your energy chart. Tap it and say what you did.
- Help with planning: every Sunday a proposal for your week on the Today tab. You decide whether to use it.
- "What you see in your data" in Energy now only shows links that are unlikely to be chance, and says them in plainer words.
- Body, feeling and mind in Energy: nine short sentences and one question, as you were used to. Version 2866 said three, that has been undone.
- A message from your coach on the Today tab no longer disappears when it arrives while you scroll.

PLEASE TEST
- Go to Energy and fill in the nine sentences and the question. Are the sentences clear, and do the scores match how you felt?
- Choose "Yes, please" at the question about the reminder. Fill in nothing for a day. Does the notification arrive around 20:00, and does a tap on it open the first sentence right away?
- Turn "Questions about your day" off again in Settings > Notifications. Is the line about the reminder in Energy gone afterwards?
- Do you see a small dot with a question mark in your energy chart? Tap it and answer. Is the moment at the right time afterwards?
- Turn on Help with planning in Settings > Functions. Does a week proposal appear on the Today tab on Sunday around 18:00? Also try "Not this week" and "View it after all".
- Do you use VoiceOver? Choose "No" at the question about the reminder. Does VoiceOver continue in a sensible place? And do you hear it when saving fails, for example in airplane mode?

FOUND SOMETHING?
In the app, go to Settings > Send feedback. Tell us what you did and what happened. A screenshot helps, but keep in mind that it can show health data.
```

## 0.2.0 (2866), 2026-12-28, 8ac05275d

New since build 2738. Everything under NEW except the last line needs a server newer than release 0.2.0 (`:edge`); the short check and the evening
reminder need one of 2026-12-28 or later. Seen in the simulator, not on a phone: the reminder and the questions in the energy chart.

```text
Bedankt voor het testen van OpenCoach!

NIEUW (de eerste vijf regels werken alleen als je server nieuwer is dan versie 0.2.0)
- Lichaam, gevoel en hoofd: de check bij Energie is veel korter. Je beantwoordt drie zinnen en één vraag. Eén antwoord is al genoeg voor een score.
- Wil je 's avonds een herinnering? Dan krijg je rond 20:00 een melding, alleen op dagen dat je nog niets hebt ingevuld.
- Vragen bij opvallende momenten: een stipje met een vraagteken in je energiegrafiek. Tik erop en zeg wat je deed.
- Hulp bij plannen: elke zondag een voorstel voor je week op Vandaag. Jij beslist of je het neemt.
- "Wat je ziet in je gegevens" bij Energie toont alleen nog verbanden die waarschijnlijk geen toeval zijn, en zegt het in gewonere woorden.
- Een bericht van je coach op Vandaag verdwijnt niet meer als het binnenkomt terwijl je scrolt.

GRAAG TESTEN
- Ga naar Energie en vul de check in. Zijn de zinnen duidelijk, en kloppen de scores met hoe je je voelde?
- Kies "Ja, graag" bij de vraag over de herinnering. Vul een dag niets in. Komt de melding rond 20:00, en opent een tik erop meteen de eerste zin?
- Zet "Vragen over je dag" weer uit bij Instellingen > Meldingen. Is de regel over de herinnering bij Energie daarna weg?
- Zie je een stipje met een vraagteken in je energiegrafiek? Tik erop en geef antwoord. Staat het moment daarna op de goede tijd?
- Zet Hulp bij plannen aan bij Instellingen > Functies. Komt er zondag rond 18:00 een weekvoorstel op Vandaag? Probeer ook "Niet deze week" en "Toch bekijken".
- Gebruik je VoiceOver? Kies bij de vraag over de herinnering "Nee". Gaat VoiceOver verder op een logische plek? En hoor je het als opslaan niet lukt, bijvoorbeeld in de vliegtuigstand?

IETS GEVONDEN?
Ga in de app naar Instellingen > Feedback geven. Vertel wat je deed en wat er gebeurde. Een screenshot helpt, maar let op: daar kunnen gezondheidsgegevens op staan.
```

```text
Thank you for testing OpenCoach!

NEW (the first five lines only work when your server is newer than version 0.2.0)
- Body, feeling and mind: the check in Energy is much shorter. You answer three sentences and one question. One answer is enough for a score.
- Would you like a reminder in the evening? You then get a notification around 20:00, only on days when you have not filled in anything.
- Questions about moments that stand out: a small dot with a question mark in your energy chart. Tap it and say what you did.
- Help with planning: every Sunday a proposal for your week on the Today tab. You decide whether to use it.
- "What you see in your data" in Energy now only shows links that are unlikely to be chance, and says them in plainer words.
- A message from your coach on the Today tab no longer disappears when it arrives while you scroll.

PLEASE TEST
- Go to Energy and fill in the check. Are the sentences clear, and do the scores match how you felt?
- Choose "Yes, please" at the question about the reminder. Fill in nothing for a day. Does the notification arrive around 20:00, and does a tap on it open the first sentence right away?
- Turn "Questions about your day" off again in Settings > Notifications. Is the line about the reminder in Energy gone afterwards?
- Do you see a small dot with a question mark in your energy chart? Tap it and answer. Is the moment at the right time afterwards?
- Turn on Help with planning in Settings > Functions. Does a week proposal appear on the Today tab on Sunday around 18:00? Also try "Not this week" and "View it after all".
- Do you use VoiceOver? Choose "No" at the question about the reminder. Does VoiceOver continue in a sensible place? And do you hear it when saving fails, for example in airplane mode?

FOUND SOMETHING?
In the app, go to Settings > Send feedback. Tell us what you did and what happened. A screenshot helps, but keep in mind that it can show health data.
```

## 0.2.0 (2738), 2026-12-26, 61af3b3b4

New since build 2672. The three things in the last line under NEW need a server newer than release 0.2.0 (`:edge`); on 0.2.0 the app leaves
them out (read from the code, not run).
With the external testers too (owner, 2026-12-26).

```text
Bedankt voor het testen van OpenCoach!

NIEUW
- De tabs onderin verspringen niet meer vlak na het starten.
- Lukt het opslaan bij Instellingen > Coach niet, dan werkt de knop "Opnieuw" nu wel.
- De tijd van een moment bij Energie kies je met de tijdkiezer van je iPhone of iPad zelf.
- Typte je iets bij Eten en kijk je even naar een andere dag, dan staat je tekst er nog als je terugkomt.
- Vette tekst groeit nu ook mee bij de allergrootste letters, en op veel schermen breken regels op betere plekken af.
- Is je server nieuwer dan versie 0.2.0? Dan zie je hoe bewerkt een product is (NOVA) voordat je het toevoegt, kun je een krachtvoorstel terugzetten en zegt Eten waarom een dag niet meetelt.

GRAAG TESTEN
- Sluit de app helemaal af en open hem opnieuw. Staan de tabs onderin meteen goed en blijven ze staan?
- Open een moment bij Energie en verander de tijd. Klopt de tijd die er daarna staat?
- Typ iets bij Eten zonder het toe te voegen, ga naar gisteren en weer terug naar vandaag. Staat je tekst er nog, en alleen op die dag?
- Zet meldingen aan bij Instellingen > Meldingen. Je server moet minstens versie 0.2.0 zijn. Komt een melding als "Training binnengekomen" aan, en opent een tik erop de goede pagina?
- Ga in Instellingen naar "Je gegevens downloaden". Kun je het bestand daarna bewaren of delen?
- Zet de tekst van je iPhone of iPad op de grootste stand en loop langs Vandaag, Week, Eten en Verloop. Valt er iets weg of staat er iets over elkaar?
- Gebruik je VoiceOver? Sla iets op in Instellingen. Gaat VoiceOver daarna naar de regel die je veranderde?

IETS GEVONDEN?
Ga in de app naar Instellingen > Feedback geven. Vertel wat je deed en wat er gebeurde. Een screenshot helpt, maar let op: daar kunnen gezondheidsgegevens op staan.
```

```text
Thank you for testing OpenCoach!

NEW
- The tabs at the bottom no longer change just after the app starts.
- When saving in Settings > Coach fails, the "Try again" button now works.
- You choose the time of a moment in Energy with the time picker of your iPhone or iPad.
- When you typed something in Food and look at another day for a moment, your text is still there when you come back.
- Bold text now grows along at the very largest text sizes too, and lines break in better places on many screens.
- Is your server newer than version 0.2.0? Then you see how processed a product is (NOVA) before you add it, you can put a strength suggestion back, and Food says why a day doesn't count.

PLEASE TEST
- Close the app completely and open it again. Are the tabs at the bottom right at once, and do they stay?
- Open a moment in Energy and change the time. Is the time you see afterwards correct?
- Type something in Food without adding it, go to yesterday and back to today. Is your text still there, and only on that day?
- Turn on notifications in Settings > Notifications. Your server has to be version 0.2.0 or newer. Does one like "Workout synced" arrive, and does a tap on it open the right page?
- In Settings, go to "Download your data". Can you save or share the file afterwards?
- Set the text on your iPhone or iPad to the largest size and go through Today, Week, Food and Over time. Is anything cut off or on top of something else?
- Do you use VoiceOver? Save something in Settings. Does VoiceOver then go to the row you changed?

FOUND SOMETHING?
In the app, go to Settings > Send feedback. Tell us what you did and what happened. A screenshot helps, but keep in mind that it can show health data.
```

## 0.1.0 (2672), 2026-12-25, 650ef36c8

New since build 2603 (2026-12-24, d3ef7f5cd). The first build with a text, so the notifications of build 2566 are in it too.
With the external testers too (owner, 2026-12-25).

```text
Bedankt voor het testen van OpenCoach!

NIEUW
- Meldingen in de app, bijvoorbeeld als er een training binnenkomt. Je zet ze aan bij Instellingen > Meldingen. Je server moet dan nieuwer zijn dan versie 0.1.0.
- Grote letters: op alle schermen is veel aangepast. Pijlen, vinkjes en knoppen groeien mee met de tekst, en regels breken op betere plekken af.
- Het gesprek met de coach blijft op zijn plek staan als er een antwoord binnenkomt of als je oudere berichten laadt.
- Doet de coach een voorstel voor je week, dan heet de knop nu "Pas het plan aan".
- Lukt het bewaren van je check-in niet omdat er geen verbinding is, dan zegt de app dat ook.

GRAAG TESTEN
- Zet meldingen aan en wacht op een echte melding, bijvoorbeeld "Training binnengekomen". Komt hij aan? Opent een tik erop de goede pagina?
- Zet de tekst van je iPhone of iPad groter en loop langs Vandaag, Week, Eten en Verloop. Valt er iets weg, staat er iets over elkaar of breekt een woord raar af?
- Stel de coach een vraag met een lang antwoord en scrol daarna terug naar oudere berichten. Springt het gesprek weg?
- Gebruik je VoiceOver? Luister dan op Presteren, Herstel en Slaap & stress. Wordt elke zin maar één keer voorgelezen?

DIT WETEN WE AL
- Bij de allergrootste letters kan vette tekst kleiner zijn dan de gewone tekst ernaast.

IETS GEVONDEN?
Ga in de app naar Instellingen > Feedback geven. Vertel wat je deed en wat er gebeurde. Een screenshot helpt, maar let op: daar kunnen gezondheidsgegevens op staan.
```

```text
Thank you for testing OpenCoach!

NEW
- Notifications in the app, for example when a workout comes in. Turn them on in Settings > Notifications. Your server has to be newer than version 0.1.0.
- Large text: a lot has changed on every screen. Arrows, check marks and buttons grow with the text, and lines break in better places.
- The chat with the coach stays where it is when an answer comes in or when you load older messages.
- When the coach suggests a change to your week, the button now says "Change the plan".
- When your check-in cannot be saved because there is no connection, the app says so.

PLEASE TEST
- Turn on notifications and wait for a real one, for example "Workout synced". Does it arrive? Does a tap on it open the right page?
- Make the text on your iPhone or iPad larger and go through Today, Week, Food and Over time. Is anything cut off, on top of something else or broken in an odd place?
- Ask the coach something with a long answer, then scroll back to older messages. Does the chat jump?
- Do you use VoiceOver? Listen on Performance, Recovery and Sleep & stress. Is every sentence read out only once?

WE KNOW ABOUT THIS
- At the very largest text sizes, bold text can be smaller than the plain text next to it.

FOUND SOMETHING?
In the app, go to Settings > Send feedback. Tell us what you did and what happened. A screenshot helps, but keep in mind that it can show health data.
```
