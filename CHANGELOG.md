# Changelog

What changed in each release of OpenCoach, and what a server needs. One version for the server images, the web and the
app (`MAJOR.MINOR.PATCH`; beta is `0.x`). A MINOR release may need a server update first; a PATCH never does. The images:
`:X.Y.Z` and `:X.Y` for a release, `:latest` for the newest release, `:edge` for everything on main between releases.

## Next (not released; in `:edge`)

- Help with planning your week, only if you want it: OpenCoach asks once, in the setup or on Vandaag, and Instellingen › Functies has the
  switch. After a yes a proposal for the next week stands on Vandaag on Sunday around 18:00, with "Neem dit plan" and "Niet deze week". **Until
  you say yes there is no proposal on Sunday any more**, also when you got one before; the question and the message need this version of the
  app or the browser. Three Sundays without an answer pause it.
- Eten says why a day does not count ("niet volledig", "niets opgeschreven") and lets you say "Ik heb alles ingevuld", also
  without a Garmin.
- The NOVA group of a product stands with the search results, before you add it.
- A strength suggestion you tapped "Gedaan" or "Negeren" on can be put back, as long as the suggestion still applies.
- The time of a moment on Energie is chosen with the phone's own time picker (app). A date you choose no longer stands in a black box in
  the dark, and stays whole at the largest text sizes.
- "Wat je ziet in je gegevens" on Energie shows a link only when chance is unlikely. It looks 26 weeks back instead of 8, and
  names what has no clear link yet. Many links it showed until now can be chance, so they go away; a new one can take a few months.
- Energie asks about a moment that stands out: a dot with a question mark in the chart and a row under it, "Wat deed je hier?", at most two
  a day and on many days none. One tap answers it or puts it aside. It says what happened, not why; the answers stay in Energie and
  the coach never sees them. It is on for who uses Energie; Instellingen › Energie has the switch.
- After a save on Instellingen the focus of VoiceOver and the keyboard goes to the row you changed (app).
- What you typed to add food and did not send yet waits for its own day when you look at another one.
- An estimate says when it could not look a product up, instead of quietly guessing, and keeps the kcal you typed yourself.
- The coach is cheaper: a chat and the daily note carry 20 recipes instead of the whole list. Instellingen › Coach says a price
  rise beforehand when one is known.
- The first calorie target that is learned from your weight starts from Garmin's average, so it no longer jumps.
- A failed save on Instellingen › Coach can be tried again (app), and the tabs no longer change just after the start (app).
- One look for buttons, one colour for text buttons, and more room for large text, in the app and in the browser.
- The server keeps how much stress Garmin counted so far at every fetch, to show stress through the day later. Nothing shows it yet.
- For who runs a server: Spring Boot 4.2, and the test stack can start with a login (`STUB_AUTH=true`). Nothing to do.

## 0.2.0

**Before you update: make a backup** (`backup.sh now`, deploy/README.md) **and copy it somewhere else.** This release changes
the database, so a server cannot go back to 0.1.0 without that backup, and from the first night on it clears old data for good
(the first two points below). Three settings in `backend.env` stop the first of the two; put them in before you update. Nothing
stops the second, the cut of the routes. A server that follows `:latest` by itself (Watchtower, Dockwatch) takes this release
without asking. The images are all you need: `compose.yml` and `backup.sh` are the same as in 0.1.0.

- **The server keeps far less of Garmin's data, and what it clears is gone for good.** Every night at 03:45 it clears
  Garmin's untouched JSON of everything older than 90 days (the numbers and what the app shows stay) and deletes a workout's
  FIT file one day after it was decoded (30 days when decoding failed). The clearing cannot be undone: a backup from before the
  update is the only place the old data stays. Copy that one backup somewhere else, because `backup.sh now --keep 14` deletes
  it after 14 nights, and set the three settings below to `0` before you ever restore it, or the next night clears it again.
  The first clean-up can take several nights, and the database files do not shrink by themselves (the next backup is
  smaller). To keep Garmin's JSON and the FIT files, set
  `OPENCOACH_RETENTION_RAW_DAYS=0`, `OPENCOACH_RETENTION_FIT_FILE_DAYS=0` and `OPENCOACH_RETENTION_FAILED_FIT_FILE_DAYS=0`
  in `backend.env` (deploy/README.md "What the server keeps of Garmin's data").

- **Routes: coordinates go for good, the area around where a workout began and ended is not stored, and each person
  chooses.** The start and end coordinates Garmin sends are taken out of every stored workout (also the ones already stored, at
  night), and a stored route keeps only the points that are at least 200 m from where the workout began and ended, both along the
  way and in a straight line, **once and final**. A workout that stays within 200 m of that spot in a straight line (a garden), or
  is shorter than about 400 m, keeps no route. A stored route is cut from its FIT file while the server still has it (the whole
  track, so a wrong first GPS fix is found); the night does that before it deletes a file, at most 200 files per person per
  night, so a long history takes several nights and a file of a route that waits stays until then. Without a file the stored
  points are cut, with the first two and the last two counting as the start and end.
  Turning routes off in the app deletes that person's stored points for good (their FIT files go the next night, also with the
  retention settings at `0`). Everyone who exists when you update keeps routes on; a new person starts with them off.
  **What stays:** Garmin's own workout name can still hold a place name ("Utrecht Hardlopen"): it is stored, shown and exported as
  Garmin sends it. A route that starts and ends elsewhere but passes or stops at your home still shows it, and a position that
  drifts slowly from an indoor start can leave points closer than 200 m. **A backup made before holds the old coordinates**, a
  restored backup is cut again the next night (the three settings above do not stop that), and with routes on a FIT file the
  server still has, and your export, hold the whole track including the start (one day by default, for ever at `0`).

- Download your data in one zip file, and delete your own account, both after your password (Instellingen › Gegevens and
  Instellingen › Account). Older backups of the server still hold a deleted account.
- Choose how long your history and your chats with the coach stay (Instellingen › Gegevens › Hoe lang bewaren). Everything
  stays until you choose; then whatever is older is deleted every night, for good.
- A second step at login: a code from your phone after your password, with ten recovery codes. Optional for everyone. Also a
  list of the devices you are logged in on, where you log one out (Instellingen › Account). Update the app first: an older
  app does not ask for the code (type it directly after your password there).
- Notifications in the iPhone and iPad app (Instellingen › Meldingen): the same ones the web app had, and a tap opens the page
  it is about. They need a server and an app that both have this. Your server encrypts them; they pass the project's relay
  `push.opencoach.nl` and Apple, which can't read them. Logging out ends them on that phone. Nothing to set up;
  `OPENCOACH_PUSH_RELAY=off` in `backend.env` turns them off.
- "Veiligheid" says in one line whether something needs action, and links to the page that explains how.
- A refresh says whether it worked. A page that stays open over midnight moves on to the new day by itself.
- Large text, in the app and in the browser: words are no longer cut, bold text and signs grow with the rest, and choices that
  do not fit go one under the other. In the app, steppers work with one VoiceOver swipe.
- Answer how a workout went with one tap under the coach's note. The button on a proposal says what it does ("Pas het plan
  aan"), and the chat stays where it is while an answer or older messages come in.
- The pain map shows front and back with a title and a way back, and the wide pages have no holes any more.
- Your own Energie activities can be managed in the app.
- A day that Garmin refuses no longer holds up the days behind it, and a body measurement of 0 counts as "not measured", so the
  weight charts no longer start at zero.
- A new address for the coach's language model may start with `http://` only for a server at home (this machine, your own
  network, a VPN such as Tailscale); any other address needs `https://`. An address you saved before, or set in
  `backend.env`, keeps working.
- The distance to your goal weight is the same everywhere, also when you are already past it.
- Many small fixes. For a server: a database error in the log no longer shows a stored value, every request has a size
  limit, and a Garmin file that cannot be saved no longer stops the others.

## 0.1.0

The first release. Before it, `:latest` followed every change on main. From now on it is the newest release; whoever
wants every change takes `:edge` (`BACKEND_TAG=edge` and `FRONTEND_TAG=edge` in `backend.env`).

**Take the new `compose.yml` and `backup.sh`** (deploy/README.md). An image update alone does not bring them:
- Both ports listen on this machine only (`127.0.0.1`). Docker's published ports go past a firewall such as ufw, so the
  address is the only lock. A proxy in Docker or on another machine needs `OPENCOACH_BIND`, the app on your own network
  `OPENCOACH_BACKEND_BIND` and `EXTRA_HOST` (deploy/README.md "Three ways to reach your server").
- Backend and frontend run read-only, without extra rights, and the running server no longer has the database owner's
  password (the container's settings still hold it, for the short step at the next start).
- `backup.sh` makes one encrypted file with the database and the keys, and restores it on an empty server.

**New since the public start (2026-12-11):**
- A "Veiligheid" page for admins, on the web and in the app: what the server knows of its own safety.
- The app checks that your server is new enough and says so when it is not.
- Saved meals, what you ate next to what you burned, vitamins and minerals, how processed your food is (NOVA), and the
  coach's cost per month.
- Check-in: sore spots stay on screen after an answer, one row answers all of them from three spots on.
- A demo server with made-up data, a privacy policy, and the site opencoach.nl.
- Images are scanned for known vulnerabilities before they are published, with a signed record of where they were built.
