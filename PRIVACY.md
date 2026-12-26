# Privacy: OpenCoach

*Laatst bijgewerkt: 23 december 2026 · English below*

## Nederlands

OpenCoach is een app voor iPhone en iPad en een webapp. Beide praten alleen met **een OpenCoach-server die je
kiest**: je eigen server, die van iemand die je vertrouwt, of de openbare demoserver met verzonnen gegevens. De maker
van OpenCoach host geen server met jouw gegevens.

### Wat de maker van OpenCoach ontvangt
Geen gezondheidsgegevens. De app bevat geen analytics, geen advertenties, geen tracking en geen eigen
crashrapportage. Zet je meldingen aan in de app, dan lopen die via een doorgeefserver van de maker; zie "Meldingen".
Verder kan de maker alleen via Apple iets zien: anonieme crashrapporten als je in iOS "Deel met app-ontwikkelaars"
hebt aangezet, en in de bèta de feedback en schermafbeeldingen die je zelf via TestFlight instuurt. Daarvoor geldt
ook het privacybeleid van Apple.

### Wat er naar jouw server gaat
Alles wat je in de app invult of laat ophalen, staat op de server die je hebt gekozen: je account, check-ins,
eten, gewicht, dagboek, trainingen, doelen en instellingen. Wie die server beheert, is verantwoordelijk voor die
gegevens. Draai je hem zelf, dan ben jij dat.

- **Garmin.** Als je een Garmin-sleutel invult, haalt je server daarmee je eigen gegevens op bij Garmin Connect.
  De sleutel staat alleen op je server. De ruwe gegevens zoals Garmin ze stuurt, wist je server na 90 dagen en het bestand
  van een training na een dag, tenzij de beheerder iets anders instelt. Wat je in de app ziet, blijft. Je kiest zelf of je
  server routes bewaart; dat gebeurt zonder het stuk rond het begin en het einde.
- **Camera en foto's.** De camera scant barcodes en maakt een foto van je eten. Een foto van eten gaat via je server
  naar het taalmodel dat op die server is ingesteld, alleen om te schatten wat erop staat, en wordt niet bewaard: niet
  op de telefoon en niet op de server. Een barcode, of het merk en de naam van een product, zoekt je server op bij Open
  Food Facts.
- **Agenda.** Als je dat toestaat, leest de app wanneer je bezet bent. Alleen begin- en eindtijden gaan naar je
  server; titels en details blijven op je telefoon.
- **De coach.** Vragen aan de coach en de gegevens die hij nodig heeft, gaan van je server naar het taalmodel dat de
  beheerder van de server heeft gekozen (een lokaal model of een dienst zoals Google Gemini). Bij een dienst gelden
  ook de voorwaarden van die dienst.
- **Feedback.** Als je server feedback aan heeft staan, wordt je bericht (met je gebruikersnaam en, als je dat kiest,
  een schermafbeelding) een melding in de GitHub-repository die de beheerder heeft ingesteld.
- **Meldingen.** Meldingen in de webapp lopen via de pushdienst van je browser. Meldingen in de iPhone- en iPad-app lopen
  via een doorgeefserver van de maker (push.opencoach.nl, achter Cloudflare) en via Apple. Je eigen server versleutelt
  de tekst, en alleen je telefoon kan die lezen. De doorgeefserver, Cloudflare en Apple zien wel dat er een melding
  komt, wanneer, en het adres van je telefoon bij Apple. De doorgeefserver en Cloudflare zien ook het adres van je
  server. De doorgeefserver slaat niets op schijf op.
  In een melding staat nooit je gewicht, wat je at of hoe je sliep. Er kan wel in staan dat je energie laag was.
  Trainingscijfers en het getal van je energie staan er alleen in als je dat zelf aanzet.

### Op je telefoon
De app bewaart het serveradres en je instellingen op het toestel, en je inlogsessie in de iOS-sleutelhanger (alleen
op dit toestel). Uitloggen of een ander serveradres kiezen wist de sessie.

### De website en de demo
De website en de demoserver lopen via Cloudflare. Cloudflare ziet daarbij je IP-adres en gebruikt dat om de pagina's
te tonen en te beveiligen. Op de website houden we zelf geen bezoekerslog bij en gebruiken we geen cookies. Wat je in
de demo invult, is zichtbaar voor andere bezoekers en wordt elke nacht gewist.

### Geen medisch advies
OpenCoach geeft inzicht en suggesties over training, herstel en voeding. Het is geen medisch hulpmiddel en vervangt
geen arts of andere zorgverlener.

### Jouw rechten
Je gegevens staan op de server die je kiest. Log je daar in en heeft de server een versie die nieuw genoeg is, dan kun je
in Instellingen je gegevens downloaden. Niet in dat bestand: wachtwoorden, sleutels, de geheime links van je agenda's, de
apparaten waarop je bent ingelogd en de adressen voor je meldingen. Je kunt er ook je account met al je gegevens
verwijderen, behalve als je de eigenaar of de enige beheerder van de server bent. In oudere back-ups van de server staan
je gegevens dan nog, en feedback die je stuurde, kan op GitHub blijven staan. Voor de rest ga je naar de beheerder van
die server. Vragen over deze verklaring of over de app: **opencoach@orlandosmits.nl**.

### Wijzigingen
Als er iets verandert, passen we deze pagina aan en zetten we de datum bovenaan bij.

## English

OpenCoach is an iPhone and iPad app and a web app. Both talk only to **an OpenCoach server you choose**: your own,
one run by someone you trust, or the public demo server with made-up data. The maker of OpenCoach hosts no server
with your data.

### What the maker of OpenCoach receives
No health data. The app contains no analytics, no ads, no tracking and no crash reporting of its own. If you turn on
notifications in the app, they go through a relay server run by the maker; see "Notifications". Beyond that the maker
sees something only through Apple: anonymous crash reports if you turned on "Share with App Developers" in iOS, and
during the beta the feedback and screenshots you send yourself through TestFlight. Apple's privacy policy covers those
too.

### What goes to your server
Everything you enter in the app or have it fetch is stored on the server you chose: your account, check-ins, food,
weight, journal, workouts, goals and settings. Whoever runs that server is responsible for that data. If you run it,
that is you.

- **Garmin.** If you enter a Garmin key, your server uses it to fetch your own data from Garmin Connect. The key is
  stored only on your server. Your server deletes the raw data as Garmin sends it after 90 days and the file of a workout
  after a day, unless the admin sets something else. What you see in the app stays. You choose whether your server keeps
  routes; it keeps them without the part around the start and the end.
- **Camera and photos.** The camera scans barcodes and takes a photo of your food. A food photo goes through your
  server to the language model configured on that server, only to estimate what is on it, and is not kept: not on the
  phone and not on the server. Your server looks up a barcode, or the brand and name of a product, at Open Food Facts.
- **Calendar.** If you allow it, the app reads when you are busy. Only start and end times go to your server; titles
  and details stay on your phone.
- **The coach.** Questions to the coach and the data it needs go from your server to the language model the server's
  administrator chose (a local model or a service such as Google Gemini). For a service, its terms apply as well.
- **Feedback.** If your server has feedback turned on, your message (with your username and, if you choose, a
  screenshot) becomes an issue in the GitHub repository the administrator configured.
- **Notifications.** Notifications in the web app go through your browser's push service. Notifications in the iPhone and
  iPad app go through a relay server run by the maker (push.opencoach.nl, behind Cloudflare) and through Apple. Your own
  server encrypts the text, and only your phone can read it. The relay server, Cloudflare and Apple do see that a
  notification comes, when, and your phone's address at Apple. The relay server and Cloudflare also see your server's
  address. The relay server stores nothing on disk.
  A notification never contains your weight, what you ate or how you slept. It can say that your energy was low. Training
  numbers and the number of your energy are only in it if you turn that on.

### On your phone
The app keeps the server address and your settings on the device, and your login session in the iOS Keychain (this
device only). Logging out or choosing another server address deletes the session.

### The website and the demo
The website and the demo server run through Cloudflare. Cloudflare sees your IP address and uses it to show and
protect the pages. On the website we keep no visitor log of our own and use no cookies. What you enter in the demo is
visible to other visitors and is deleted every night.

### No medical advice
OpenCoach gives insight and suggestions about training, recovery and food. It is not a medical device and does not
replace a doctor or other health professional.

### Your rights
Your data is on the server you choose. If you log in there and the server's version is new enough, you can download your
data in Settings. Not in that file: passwords, keys, the secret links of your calendars, the devices you are logged in on
and the addresses for your notifications. You can also delete your account with all your data there, unless you are the
owner or the only admin of the server. Older backups of the server still hold your data then, and feedback you sent may
stay on GitHub. For anything else, ask that server's administrator. Questions about this policy or the app: **opencoach@orlandosmits.nl**.

### Changes
When something changes, we update this page and the date at the top.
