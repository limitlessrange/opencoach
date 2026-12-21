# Privacy: OpenCoach

*Laatst bijgewerkt: 16 december 2026 · English below*

## Nederlands

OpenCoach is een app voor iPhone en iPad en een webapp. Beide praten alleen met **een OpenCoach-server die je
kiest**: je eigen server, die van iemand die je vertrouwt, of de openbare demoserver met verzonnen gegevens. De maker
van OpenCoach host geen server met jouw gegevens.

### Wat de maker van OpenCoach ontvangt
Geen gegevens uit de app. De app bevat geen analytics, geen advertenties, geen tracking en geen eigen
crashrapportage. Alleen via Apple kan de maker iets zien: anonieme crashrapporten als je in iOS "Deel met
app-ontwikkelaars" hebt aangezet, en in de bèta de feedback en schermafbeeldingen die je zelf via TestFlight
instuurt. Daarvoor geldt ook het privacybeleid van Apple.

### Wat er naar jouw server gaat
Alles wat je in de app invult of laat ophalen, staat op de server die je hebt gekozen: je account, check-ins,
eten, gewicht, dagboek, trainingen, doelen en instellingen. Wie die server beheert, is verantwoordelijk voor die
gegevens. Draai je hem zelf, dan ben jij dat.

- **Garmin.** Als je een Garmin-sleutel invult, haalt je server daarmee je eigen gegevens op bij Garmin Connect.
  De sleutel staat alleen op je server.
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
- **Meldingen.** Pushmeldingen in de webapp lopen via de pushdienst van je browser. Ze bevatten geen gewicht, eten,
  slaap of andere gezondheidsgegevens; hooguit trainingscijfers (afstand, duur) als je dat zelf aanzet.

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
Je gegevens staan op de server die je kiest; inzien, verbeteren en verwijderen regel je met de beheerder van die
server. Vragen over deze verklaring of over de app: **opencoach@orlandosmits.nl**.

### Wijzigingen
Als er iets verandert (bijvoorbeeld pushmeldingen via Apple), passen we deze pagina aan en zetten we de datum bovenaan
bij.

## English

OpenCoach is an iPhone and iPad app and a web app. Both talk only to **an OpenCoach server you choose**: your own,
one run by someone you trust, or the public demo server with made-up data. The maker of OpenCoach hosts no server
with your data.

### What the maker of OpenCoach receives
No data from the app. The app contains no analytics, no ads, no tracking and no crash reporting of its own. The
maker sees something only through Apple: anonymous crash reports if you turned on "Share with App Developers" in iOS,
and during the beta the feedback and screenshots you send yourself through TestFlight. Apple's privacy policy covers
those too.

### What goes to your server
Everything you enter in the app or have it fetch is stored on the server you chose: your account, check-ins, food,
weight, journal, workouts, goals and settings. Whoever runs that server is responsible for that data. If you run it,
that is you.

- **Garmin.** If you enter a Garmin key, your server uses it to fetch your own data from Garmin Connect. The key is
  stored only on your server.
- **Camera and photos.** The camera scans barcodes and takes a photo of your food. A food photo goes through your
  server to the language model configured on that server, only to estimate what is on it, and is not kept: not on the
  phone and not on the server. Your server looks up a barcode, or the brand and name of a product, at Open Food Facts.
- **Calendar.** If you allow it, the app reads when you are busy. Only start and end times go to your server; titles
  and details stay on your phone.
- **The coach.** Questions to the coach and the data it needs go from your server to the language model the server's
  administrator chose (a local model or a service such as Google Gemini). For a service, its terms apply as well.
- **Feedback.** If your server has feedback turned on, your message (with your username and, if you choose, a
  screenshot) becomes an issue in the GitHub repository the administrator configured.
- **Notifications.** Push notifications in the web app go through your browser's push service. They contain no weight,
  food, sleep or other health data; at most training numbers (distance, duration) if you turn that on.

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
Your data is on the server you choose; ask that server's administrator to see, correct or delete it. Questions about
this policy or the app: **opencoach@orlandosmits.nl**.

### Changes
When something changes (for example push notifications through Apple), we update this page and the date at the top.
