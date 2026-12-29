# Next Levels

**What to do next and in which order: the repo's GitHub issues** (since 2026-12-20, labels `P0` to `P6`;
`docs/backlog.md` from 2026-12-14 to 2026-12-20, its rows became issues with `BL-n` in the title). This file is the
record of what was built, ruled and deferred; open items below are mirrored there as issues.

## One public repo (ADR 0052)
Owner, 2026-12-28: one repo, not two; an open-source project where something new only appears now and then is odd, and two is needless upkeep.
- [x] `limitlessrange/opencoach` is the one working repo: normal commits, CI, images and releases, and a check of every commit before it is pushed. Everything above and
  below that speaks of a private repo, its runner or a sync was true until then; a `#n` or a commit in it belongs to that old repo.
- [ ] Feedback from the app becomes a public issue without the sender's name (ADR 0052 §4).

## Energie, more to go by: STARTED 2026-12-26
Owner's order: first links you can trust, then spotting events by itself, then looking ahead, the week on one page, planning the day.
- [x] Step 1 (#336, 2026-12-26), server, web and app: a link on "Wat je ziet in je gegevens" only when chance is unlikely, over 26 weeks, and one line with what
  has no clear link yet (ADR 0034 §19). Simulated: an activity that does nothing got a link 76-90% of the time, now under 1%.
- [x] Before step 2 (#338, 2026-12-27), server only: every fetch keeps the four stress totals of the day so far (V72, ADR 0005 "Stress totals"). Nothing shows
  them; after about two weeks of days a look at whether they say anything (#351).
- [x] Step 2 (#339, 2026-12-27), server, web and app: a dot with a question mark at a moment that stands out, with a row and one question (ADR 0034 §20, V73). No question
  about a high heart rate (owner). VoiceOver on the iPhone still has to be listened to (#354).
- [x] An evening reminder (first half of #245, 2026-12-27), server, web and app: once the question "Wil je 's avonds een herinnering?", for a push at 20:00 only on a
  day that has nothing filled in (ADR 0035 §11, V74). Why: the hard part is starting, not finishing.
  Four weeks after it is on the server a count shows whether more days are started (needs the owner's yes again). It came with a shorter list
  of three sentences, **taken back on 2026-12-28 before any server ran it**: the nine sentences follow a method, and fewer is not better (owner; ADR 0035 §11.17).
  Still open in #245: a moment that names the part it charges.
- [x] Something small at a very low score (#362, 2026-12-28), server, web and app: a score of 25 or lower for Lichaam, Gevoel or Hoofd offers one small thing to do, twelve in all and in our own words
  (ADR 0035 §12, V75). At most once a week, never on top of anything, with "Niet nu", "Nooit meer tonen" and a switch in the settings. No sentence that sends anybody to a doctor or a talk (owner). The coach never sees it.
- [x] The scores beside the watch (#353, 2026-12-28), server, web and app: "Je horloge en wat jij invulde" on the same page says whether Lichaam, Gevoel or Hoofd goes together with the
  night, the energy at waking, the stress or the lowest energy of the day (ADR 0034 §21; nothing new is stored). From 30 days with an answer and a measurement; until then it counts. Simulated: 1.4%
  of the values get a false link, a strong real one is found in 61% when 6 of 7 days are filled in.
- [x] Step 3, looking ahead (#340, 2026-12-28), server, web and app: one sentence under the number, "Als je dag gaat zoals gewoonlijk, kom je rond 16:30 onder jouw grens." It comes from the person's own last 4 weeks,
  only between 08:00 and 22:00 and only when those days agree; otherwise there is nothing (ADR 0034 §22; nothing new is stored). A count before it was built: right in more than 7 of 10 cases,
  the first sentence of a day in about half.
- [x] The sheet behind "Vanochtend" said that the resting heart rate was lower when it was higher, and the other way round (#370, 2026-12-28): the server's word now says where the value itself lies
  (ADR 0034 §10.1), so web and app are right as soon as the server has it, without a new app. The sentence "minder dan je gewoon hebt" was right and stays.
- [x] "Laagste vandaag" and "Laagste gisteren" could be the low of the evening before, just after midnight (#371, 2026-12-28): the server now takes the lowest from 08:00 to midnight (ADR 0034 §6.1). Before
  08:00 there is no lowest yet (a dash). Web and app are right as soon as the server has it, without a new app.
- [x] A row without a value under "Cijfers van vandaag" was read by VoiceOver as its name only (#374, 2026-12-28): it now says "geen waarde" (`energy.row.none`), and the web says the same beside its dash,
  which a screen reader may skip. What is drawn is the same. The app part comes with the next app version.
- [x] The line in the chart could go under "Laagste vandaag", because the chart starts at midnight and the lowest at 08:00 (#373, 2026-12-28): the row now reads "Laagste vanaf 8 uur ’s ochtends", today and
  yesterday, and the chart's text for a screen reader says it too. The app part comes with the next app version.
- [x] Step 4, looking back (#241, 2026-12-28), server, web and app: "Terugkijken" behind Energie shows seven days as one large chart with what was filled in under it, and twelve weeks as four small pictures
  with the average of every four weeks. The web prints it on one A4 sheet without a name. It says nothing about better or worse (ADR 0034 §23; nothing new is stored). The app does not print. Printing is
  seen in Chrome only, not in Safari or Firefox. In the night the clock goes back the line has a gap (#372).
- [ ] Left of steps 4 and 5: #351 (stress strip), #341 (plan the day).
- [x] Chance in "Wat werkt voor jou" and "Na je momenten" too (#337, 2026-12-28), server, web and app: a card says "Duidelijk effect" only when chance is unlikely, and says so
  when it may just as well be the fixed days of the week (ADR 0008, amendment #337; it covers this page's part of #343). Simulated without any link: 16% to 88% of the cards said clear, now at most 0.5%. People will see fewer
  clear cards than before. Still open: "Je lichaamslog" on the same page (#365) and the web's legend (#367).
- [x] The faults found after steps 1 and 2 (2026-12-28), web and app: lines that change by themselves in the app (#354), saves, edits and undos of one moment that crossed each other (#355), the
  score rows at 200% text (#357), Gisteren that kept a line when the tab changed (#358), an older switch in Meldingen (#359).
- [ ] Found on the way: #343 (a link that is really the weekday), #347 ("Na je momenten" only names what was different), #342 and #364 (later).

## Help with planning, the week planner (ADR 0051, #246): STARTED 2026-12-26
Owner's answers on the design (`docs/design/ux/2026-12-26-week-planner.md` §5): two buttons, on Vandaag, on Sunday, and nobody gets a proposal without a yes.
- [x] Step 1 (#332, 2026-12-26), server, web and app: "Kun je hulp of een duwtje gebruiken bij het plannen van je week?" in the setup and once on Vandaag
  (Friday to Sunday, from a week after the setup), the switch "Hulp bij plannen" under Weekplan, and a Sunday draft only after a yes (V70). Somebody who already used
  OpenCoach gets no Sunday draft until they say yes; who only has app 0.2.0 sees no question until they update (goes in the next release text).
- [x] Step 2 (#333, 2026-12-27), server, web and app: on Sunday around 18:00 and on Monday one message on Vandaag with the week proposal, "Neem dit plan" and
  "Niet deze week", each to undo the same day; it takes the place of the evening note and of the draft card. Three Sundays without an answer = a pause (a Sunday on which
  the app was not opened counts), one tap on "Weer sturen" ends it. `week_message` (V71) with its plan's status says how many proposals are taken (H31).
- [ ] Steps 3 to 5 (#334): only after a look at how many proposals are taken.

## Beta, then launch (ADR 0044): STARTED 2026-12-14
Owner: a long beta through TestFlight, then live (decided after the beta). The app is a client of a self-hosted
server; releases instead of "main is production"; a demo server and a push relay on `opencoach.nl`.
- [x] Paid Apple Developer account (individual), App ID `com.limitlessrange.opencoach` with Push, App Store Connect
  app "OpenCoach" (2026-12-14). Bundle ID changed in `project.yml` (68f00437, ADR 0039 §2 amended).
- [x] B0: first archive and upload from the owner's Mac, 2026-12-14: 0.1.0 (1) uploaded through Xcode Organizer
  (the Release archive first ran out of Java heap: fixed in `build-kotlin.sh`, f75fd891). Since 2026-12-21 (#32) the
  build number is the commit count of the archiving checkout, set by the "Set build number" phase; archive from a full
  clone at the tip of main (`mobile/README.md` "Archive and upload"). Seen on a Release archive on 2026-12-21: 0.1.0
  (2141) from 54931d5c, the number in the archive and in the built app.
- [x] B0: Beta App Review approved 0.1.0 (1) (owner, 2026-12-15). 0.1.0 (2) (demo
  button, OpenCoach project name) uploaded and live the same day, public link on (BL-011). Build 3 is next.
- [ ] B0: the owner invites testers.
- [ ] B0: the household phones move from the old `dev.garmincoach.app` install to the TestFlight app (server address
  and login once more), then delete the old app.
- [x] CI publishes `:edge` from main next to `:latest` (2026-12-21, BL-003 #30; `tools/image-latest.sh <image> <sha>
  latest edge`): the same scanned and attested digest gets both, so nothing changes for a server until it moves.
- [x] The owner's server has the closed doors of ADR 0046 §1.1 and §1.3 (2026-12-21, #27, homelab a13145b, deployed with
  a dump first): the backend port only on the host, the database on an internal network, read-only containers without
  capabilities; Gatus checks the backend through the frontend; the updater keeps its newest 3 dumps per stack.
- [x] The owner's server and the demo follow `:edge` (2026-12-21, at the owner's request; homelab 3b55f30): the pins in
  `stacks/garmincoach-server` and `stacks/opencoach-demo` say `:edge@sha256:…`, synced with the homelab Ansible role
  (`stacks_allow=config,recreate`, files only, nothing restarted); the updater follows `:edge` from the next night.
- [x] B1: HTTPS self-host docs (2026-12-21, #35): `deploy/README.md` "Three ways to reach your server" (a proxy with a
  certificate, Tailscale, the app on your own network); what was tested is in ADR 0044 §7.
- [x] B1: releases, the tooling (2026-12-21, #31): `tools/release.sh` (checks, prepare, `--push` after the owner's yes),
  `tools/image-tags.sh` (main `:edge`, a release `:X.Y.Z`/`:X.Y`/`:latest`), `tools/upgrade-check.sh`, `CHANGELOG.md`
  with 0.1.0; ADR 0044 §3 "Built".
- [x] B1: a speed check before every release (2026-12-23, #302): `tools/performance-check.sh`, five years of made-up data, the
  release before against the new version with Gatling; ADR 0044 §3.
- [x] B1: the first release, 0.1.0 (2026-12-21, owner's yes): https://github.com/limitlessrange/opencoach/releases/tag/v0.1.0,
  from 3dfba5c6; images `:0.1.0`, `:0.1` and `:latest` of backend, stub and frontend, attested. The upgrade check ran from
  the public image of 2026-12-18 (green, no migration in between).
- [x] B1: release 0.2.0 (2026-12-26, owner's yes): https://github.com/limitlessrange/opencoach/releases/tag/v0.2.0, from aca0154e;
  images `:0.2.0`, `:0.2` and `:latest` of backend, stub and frontend, attested. The upgrade check from 0.1.0 tried migrations for the
  first time (V62 to V69): no row lost. The speed check: no page slower than in 0.1.0. App 0.2.0 (2738)
  went to TestFlight the same day, from 61af3b3b, with #328 and #329 (owner's yes; `docs/testflight.md`).
- [x] B1: the app with version 0.1.0 to TestFlight (2026-12-21, at the owner's request, from the command line:
  `xcodebuild archive` in Release with the owner's team, then `-exportArchive` with `destination upload` and
  `-allowProvisioningUpdates`, Xcode's automatic signing): 0.1.0 (2141), "Upload succeeded"; the archive is in the
  Organizer. Again on 2026-12-22, the same way, from 5b0b13e6: 0.1.0 (2469), with the P1 list and #289 to #294.
- [x] B1 version check (BL-005, ADR 0044 §4), built 2026-12-19: `GET /api/auth/session` always says
  `server: {version, api}` (api 1, no build sha). The app carries a minimum pair (api 0, so nobody is turned away yet);
  below it, the "cannot reach" frame shows "Werk je server bij" with the versions, a link to the update docs, a line for
  whoever does not run the server, retry and another address, and makes no other call (the demo button too). Open:
  remember "too old" per address before the minimum is first raised (BL-314), the link in the in-app Safari (BL-316).
- [x] TestFlight public link open since 2026-12-15 (BL-011, ahead of the rest of B1); both home pages of the site use it.
- [x] Public site `opencoach.nl` built 2026-12-15 (BL-009; ADR 0044 §8 amendment): top-level `site/`, plain HTML/CSS,
  no JavaScript, no external requests. The owner picked direction C "Dag en nacht" of three
  (`docs/design/site/directions/`; build shots `docs/design/site/build-shots/`). NL at `/`, EN at `/en/`, privacy
  pages `/privacy/` and `/en/privacy/` verbatim from `PRIVACY.md`, support = GitHub issues. Product images from the
  stub fixtures (`SiteShotsSnapshotTest`, WebP). Image `opencoach-site` (nginx-unprivileged, strict CSP) published
  by `.github/workflows/site.yml`; deploy note in `site/README.md`.
- [x] Site live (BL-194, #33; closed 2026-12-24 after the owner looked at it on an iPhone): the container on the home server, the
  Cloudflare tunnel and DNS records (`site/README.md` "Deploy"); App Store Connect has the support URL `https://opencoach.nl/` and privacy URL `https://opencoach.nl/privacy/`.
- [x] B1 demo server, code (ADR 0044 §5.1 D1-D17, branch `t3/demo-server`, BL-007 and BL-008 landed): demo mode in
  the backend (start guard, `DEMO_READ_ONLY` refusals, wipe at start, nightly exit 04:30, session `demo` block),
  `deploy/demo/`, CI image `opencoach-stub`, the app's empty server field + "Probeer de demo", the web login demo
  notice and button; both clients map refusals to "Niet beschikbaar in de demo". Three review rounds on the login
  flow (D17: one synchronous guard for every server call, a failed demo restores server and username).
- [x] Live since 2026-12-15; the App Store Connect review notes point to it (BL-188, #34; closed 2026-12-24). Later demo extras (D13): BL-189.
- [x] The household phones run the TestFlight app, the old app is gone (BL-002, #29; owner, 2026-12-24).
- [x] B2, the building (ADR 0050, 2026-12-23): push relay, server and app, see "Notifications in the app" below. No
  `ApnsPushSender` and no App Groups: the relay speaks Web Push, so the server's existing sender does it.
- [x] Xcode project, targets, schemes, app folder and the Kotlin framework renamed from `GarminCoach`/`GarminCoachKit`
  to `OpenCoach`/`OpenCoachKit` (owner, 2026-12-15; BL-015, ADR 0039 §2 second amendment). After pulling: delete
  `mobile/iosApp/GarminCoach.xcodeproj`, run `xcodegen`, open `OpenCoach.xcodeproj` and choose the team again.
- [x] The code followed (owner, 2026-12-15; BL-195, ADR 0039 §2 third amendment): packages `dev.garmincoach.*` are
  `dev.opencoach.*`, `OpenCoachApi`, `OpenCoachApplication`, comments, agent files and current docs. Only names moved;
  names tied to data or a running install stay (the list is in CLAUDE.md). Older entries below keep the old paths.

## Notifications in the app (#36, #37; ADR 0050, `design/ux/2026-12-23-app-notifications.md`): built 2026-12-23, relay live, in TestFlight and seen on a phone 2026-12-24 (retro 069)
- [x] The relay (`backend/push-relay`, a module of its own on the JDK alone): takes the server's encrypted Web Push body and hands it to Apple. No database,
  nothing on disk, limits per sender and per phone, only Apple's own "this token is gone" ends a phone.
- [x] The server sends to a phone as to a browser (V66: a phone's row hangs on its login, so logging out or an ended session ends its notifications).
  `OPENCOACH_PUSH_RELAY` is on by default, `off` turns it off.
- [x] The app: a button on Instellingen › Meldingen that says "on" only after a test was accepted, an extension that decrypts on the phone, taps that open the
  page and ask first when a form holds unsaved work. The keys go before anything else when somebody logs out.
- [x] `deploy/relay/` with its guide.
- Tried in the simulator on 2026-12-23, against the synthetic server, the real relay and a stand-in for Apple: turning on, the general line of a message, seven
  taps, a tap over a half-filled form, logging out, a session ended elsewhere, a relay that is down, iOS refusing. The simulator could not show Apple taking a
  message or the extension decrypting (`simctl push` never starts an extension); a phone did, see below.
- [x] The privacy text (2026-12-23) and the relay on `https://push.opencoach.nl` (2026-12-24), each after the owner's yes. Healthy from outside, its port closed on the
  home network, and it can reach only the internet. Apple takes the key: a push for a made-up phone came back as `BadDeviceToken`, not as a refusal of the key.
- [x] TestFlight build 0.1.0 (2566), after the owner's yes (2026-12-24): the export is signed for distribution with `aps-environment` = `production`.
- [x] The test notification on the owner's iPhone (2026-12-24, build 2566): Apple accepted it and the phone showed the decrypted text.
- Closed on the owner's word (#36, #37) without the rest of the phone checklist: a normal notification (such as "Training binnengekomen", #108), a locked phone,
  the general line after a restart, two of one type, taps, VoiceOver and airplane mode were not checked on a phone. What turns out wrong gets an issue of its own.

## All open issues, as far as they go without the owner: built 2026-12-26 (retro 076)
- [x] Faults a user meets: the tabs no longer change just after the start (#328), "Opnieuw" on Instellingen, Coach repeats the save (#329), the first learned
  calorie target starts from Garmin's average and does not jump (#222), an estimate says when a product could not be looked up and keeps the kcal you typed (#228,
  #229), Eten and Gewicht say why a day does not count and take "Ik heb alles ingevuld" without a Garmin too (#221), a coach card you put away says "Niet
  opgeslagen" (#247), a day with a slow connection no longer shows the sums of another day (#235, #236).
- [x] Three small features: the native time picker for a moment on Energie (#242, ADR 0034 §18), the NOVA group before you add a product (#238, ADR 0042), a strength
  suggestion you decided on can be put back (#252, ADR 0015). Week views, the coach naming the group and an exercise browser stay open there.
- [x] The coach costs less: 20 recipes in place of 150 per message (#226). A price rise that is known is said beforehand (#225, ADR 0043).
- [x] The small points of look and large text, web and app (`design/v5/rulings-2026-12-25.md`): text buttons in one colour (#220), buttons with one shape, the
  pressed state (#208), the focus after a save on the row that changed (#145), and some twenty old design notes checked with a picture and closed.
- [x] Tools: Spring Boot 4.2.1 (#256), TypeScript 6 and jest-dom 8 (#257), offline tests for the release script (#275, #310), one wait command for a free machine (#287),
  a login on the synthetic stack (`STUB_AUTH=true`, #259), the site shows today's app (#316).
- Left, because it needs the owner, a phone, money or a shaping round of its own: each of those issues has a comment with a proposal.

## The app at the largest text sizes, bold text and every page: built 2026-12-25 (retro 075)
- [x] Bold text grows as far as the plain text beside it (#327, `design/v5/system.md` §15.2): the cap per role is gone, so a name is never smaller than its note.
  Only words inside a shape (a button, a chip, a tab) stop at the button's size. A test holds every role at every text size; the local fixes of retro 074 are out.
- [x] What the design review left (#323): a number stays with its unit, no line starts with a dot, a tick, mark or spinner stands at the first line, the labels
  of a group share one column, headings and rows stack where they do not fit, "Opnieuw" is a button under "Niet opgeslagen". Two decisions of the owner
  (2026-12-25): "Soort" and the switch on Verloop go left under each other when they do not fit in a row; the words of a chart's legend grow to 24 points.
- [x] The pages nobody had looked at with large text: the day with its score, Alle cijfers and the form of a workout had numbers and words in pieces.
- [x] The sixth tab on an iPad (#325): looked at in the simulator, not visible, closed. It did show that the tab bar jumps
  shortly after every start: Energie comes in only once the server has said which functions are on (#328, P1).
- Left for later: "Opnieuw" on Instellingen, Coach does nothing after a failed save (#329, P1, older); small points of size and place (#330); the snapshot tests (#331).

## Large text on Vandaag and in the app, a list that is read again: built 2026-12-25 (retro 074)
- [x] Web, a phone with its text at 200 % (#321, P1): no word leaves its card on Vandaag, a long word gets a hyphen instead of a cut. Week puts the time above
  the title, a source and a note stand under what they squeezed into a column of one word, "gelijk" is a key above the VO2 chart.
- [x] App, large text (#283, #322, #171; `design/v5/system.md` "Large text in the app"): arrows, ticks, steppers and marks grow with the words; a value is never
  smaller than its name or than the plain value beside it; a range keeps its dash; an address no longer makes its line smaller. "Hoe zwaar was het?": three in
  one row or all under each other (owner, 2026-12-24).
- [x] A list whose refresh failed, or was replaced by a change of your own, is read again at the next opening (#285); a history read that hangs no longer
  blocks the next one, and the retention rows stay off while a refused choice is read again (#218). Web and app: coming back to that page during a save can no
  longer put the old choice back.
- Left for later: the cause of the small bold names in the app, fixed so far only where it was found (#327); what the design review left (#323 app, #324 web); an iPad
  of 1000 points or wider shows a sixth tab for one moment (#325); a React warning in development only (#326).

## Seven looks the owner decided, the coach chat and the water sentence: built 2026-12-24 (retro 073)
- [x] The owner's seven looks (#320, `design/v5/system.md` "Signs, the training form and the pain map"). Web: icons, arrows and switches grow with a larger browser text
  (1.5 times at 200 %), a page just under the sidebar's step stands in the middle, the pain map opened from Vandaag keeps Vandaag lit, a muscle picked in the
  diary has a look of its own. App: an arrow in a button is as big as those around it. Both: in the training form a lone "Anders" is as wide as the others, and the
  two lists stand left once their options go one a row.
- [x] App, the coach chat (#209): a proposal card that arrives after its message is shown whole, "Eerdere berichten" keeps your place, the keyboard no longer moves what
  you read further up, and a reply higher than the screen starts at its first line.
- [x] Without a water measurement a steady week says nothing about water, web and app (#183, ADR 0036 D10).
- Left for later: two words outside their card on Vandaag in the evening at very large text (#321, older), a dozen arrows in the app that do not grow (#322).

## Large text on the web, the pain map, login and the wide pages (three groups): built 2026-12-24 (retro 072)
- [x] Web, text at 200 %: a range ("7-9") stays on one line, buttons, languages and dates stay inside their box (#319). The sidebar follows the text size:
  with twice as large text a window under 1400 px has the tab bar, as it has when you zoom in (#314).
- [x] "Er doet iets pijn" from Vandaag is one task: its own title, a way back, front and back of the body side by side and the list of all parts right under it. A mark says
  how bad a spot is and nothing else, and a tap just beside a muscle counts for the nearest one (#210, ADR 0028 item 12).
- [x] A refused login puts the cursor in the emptied password field; "Overal uitloggen" asks first; a changed password closes its form (#200).
- [x] Presteren, Herstel and Slaap on a wide window: two columns that run on, without holes (#180). The lines of the weight charts keep their width on a phone (#181).
- [x] `next dev` no longer writes into `frontend/AGENTS.md` (#219).
- Closed without building, after a look at the code of today: #197.

## Large text on the web and the app, and small faults (three groups): built 2026-12-24 (retro 071)
- [x] Web, a phone with its text at 200 %: "Gepland / Gedaan / Overgeslagen" stand under each other instead of over each other (#311, P1). The same check on
  27 pages found more: no page is wider than its window, choices stack, and names, tables and charts keep their words (#318).
- [x] No line starts with the dot between two parts, web and app; at the accessibility sizes the app puts the parts under each other without dots (#312). The
  app's Week at the largest size had a past day's name at one letter a line; that is gone too.
- [x] Vandaag in the app: no loose ›, "Bijgewerkt 21:38" stays together, the triangle is back (#317).
- [x] "Foto" is an outlined button with a camera (#313); an empty model address asks for the address (#297, ADR 0021 §10); the weigh-in text says it once and
  "Actie nodig" stands out (#281, ADR 0022).
- `tools/screenshot.mjs --text <percent>` sets the browser's own text size: a font size on the page's root is not the same (media queries don't follow it).

## P5, "good, but not pretty": Vandaag, Gewicht, Eten and the shell (three groups): built 2026-12-24 (retro 070)
- [x] Vandaag and Gewicht: day word and readiness no longer touch on a narrow phone (#309), the goal and "geen trend" are two sentences (#298), a ›
  never stands alone on a line at large text (#215), the why card says the same in app and web in the evening, after a session and
  without a night (#213), and "Training, herstel en slaap" opens in view (#212).
- [x] Eten: what you save, skip, hide, copy or delete after midnight in a page left open stays in view (#280, ADR 0048 R27); lines and units of fixed meals and the
  weight readout at large text (#189, #190, #191); the head of the page on a narrow phone and adding on a wide window (#192); the web's day rail and own Energie activities (#282).
- [x] The check-in says "geen verbinding" when the server gave no answer (#211); the web's sidebar grows with the text (#216); the empty chat names only
  parts that are on, and the web points at the place where the Garmin key is (#188). Found on the way: "Koppel Garmin" on the web's Energie page led to a page without the key.
- Closed without building, after a look at the code of today: #177, #179, #186, #203, #207.
- [x] Owner, 2026-12-24: the web's date line on a phone has a short month, so "Bijgewerkt" stays beside it (#175), and the button on a coach proposal says
  what it does: "Pas het plan aan" / "Change the plan", was "Doe maar" / "Go ahead" (#223).

## P3, as far as it goes without the owner (#109 to #126): 2026-12-24 (retro 067)
- [x] At the accessibility text sizes the food search hint is "Naam of barcode", and a word that is broken gets one hyphen, not two (#121, D91).
- [x] Owner: the logo stays (#120) and so do the greens of a good day in the dark theme (#119). Eight more were solved before or merged.
- [x] Counts on the owner's server, with their yes (#124): the finer Body Battery curve works, and its history is not fetched again (#117: the 28-day
  windows are full by themselves around 3 January).
- [x] Owner, after those counts (about 1 in 18 workouts got an answer): when the coach's note asks how a workout went, "Ging goed" and "Zwaar" stand under
  it, one tap in the app and on the web (#118, ADR 0027 N8).
- Not built: the last-workout card passing over a short walk (#122). No screen shows that card since design v3; the question was out of date.
- [x] Owner, 2026-12-24: Perplexity works with a real key (#112), and the app was checked on the phone (#126).
- Left: the coach's cost in mid January 2027 (#113).

## Five faults a user meets (#276, #277, #278, #295, #303, with #296 and part of #215; ADR 0048 R36 to R40): built 2026-12-24 (retro 066)
Owner: a fault that users meet is P1, also when a review found it.
- [x] Before the first fetch Vandaag, Herstel and Slaap no longer say that the watch has not sent the sleep: it comes with the first fetch (#276, R36).
- [x] A session whose time has passed gets no advice for beforehand, and a proposal that can no longer be accepted is not shown (#277, R37).
- [x] An activity whose details or file could not be fetched comes back by itself: a day later, and from the tenth attempt once a week (#278, R38, V67).
- [x] The app shows the keyboard focus on all its shared controls, and at the largest text the ring on a tab crosses no letter (#295, R39).
- [x] Gewicht: the big dot of the small chart is the weigh-in of the number above it, no longer the average (#296); at the largest normal text size no
  word breaks in two (#303, #215, R40).
- Left: the cause of the feedback in #303 is not proven, because its screenshot stands behind the owner's login; the loose "›" at the largest
  accessibility text (#215). Still to do on a real iPad: the ring with a keyboard.

## What the guardrail retro found (#289 to #294, #217; ADR 0048 R34, R35): built 2026-12-22 (retro 064)
Owner: fix the findings of that look back right away. The question behind each was: which check would have caught this by itself?
- [x] The light checks of the repository run on the laptop before a push (#289): shell scripts and workflows, the numbering and the header of a new
  migration, copies of fixtures that must stay equal (`tools/repo-check.sh`, area `repo` in `tools/verify.sh`). Three copies had drifted.
- [x] The tests of the backend's structure run in seconds, without Docker (#290: `:core:guardTest`, `:app:guardTest`).
- [x] A language model gets plain `http` only on your own machine or home network (#291, R34). An address saved before keeps working.
- [x] The distance to the goal weight comes from the server (#292, R35: `toGoalKg`, `goalReached`). Web and app counted it each in their own way: someone
  already under the goal read "nog 2,0 kg" on one page and "bereikt" on another.
- [x] Every part you can tap in the app names what it is, or the app does not build (#293); a drawn check mark is no longer read aloud. With a keyboard on an
  iPad you see where you are (#217).
- [x] The numbers of the database locks stand in one list, and two the same is an error (#294, `AdvisoryLock`).
- Left as issues: #295 (keyboard focus on the main buttons), #296 (the big dot in the small weight chart), #297 (an empty model address),
  #298 (two lines in the weight tile), #299 (rows VoiceOver may read twice). Still to do on a real iPad: the ring with a keyboard.

## The P1 list in one night (#39 to #99; ADR 0048, ADR 0049, v5 `p1-app-rulings.md`): built 2026-12-22 (retro 063)
Owner: finish the whole P1 list in one night, by a session with its own agents. 61 issues; what each fix decided is in ADR 0048.
- [x] Bugs and small risks, backend, web and app (#39, #42 to #44, #48 to #76, #85, #86, #95 to #99; #59 was already right): a database error in the
  log no longer shows a stored value; every request has a size limit; the daily limits hold with two requests at once; an address lookup counts in the
  15 seconds; one Garmin file that cannot be saved no longer stops the rest; a page left open past midnight moves on; "Veiligheid" starts with one line.
- [x] The app at large text, and its small visual ends (#77 to #82, #84, #87 to #94): one text layer decides where a word may break (`ui.components.Text`,
  a lint test holds it); steppers work with one VoiceOver swipe; own Energie activities in the app; an iPad has five tabs under 1000 points and six from there.
- [x] Your own data (#45, ADR 0049 §1): one zip with everything but keys, and deleting your own account, both after the password.
- [x] A period per person for history and for coach chats (#46, ADR 0049 §2). Default: keep everything. Nothing goes before the person chose a period and
  confirmed the numbers.
- [x] A second step at login (#47, ADR 0049 §3, V63): a code from an authenticator app, ten recovery codes, optional for everyone; "Apparaten" shows where you
  are logged in and ends a session; an admin can take the step off for someone else. An older app types the code behind the password.
- [x] Less stored (ADR 0046 §2; owner's yes on 2026-12-22, after a separate backup of the own server): raw Garmin JSON after 90 days and FIT files a day
  after decoding (#40, V64); routes per person, off for new people, the first and last 200 m never stored (#41, V65). Both delete stored data for good.
- [ ] Only by ear: VoiceOver on a real phone (#83). On a real phone too: saving the data file (#284).
- Left as issues: #276 to #288.

## Less data to leak, first part: closed ports and tighter containers (ADR 0046 §1; BL-243, BL-246, BL-247): built 2026-12-17
Owner: we handle very personal data, and people who self-host may not handle it well. The server's `compose.yml` now gives a
careless host more by itself: both ports answer on the machine only (`OPENCOACH_BIND`, `OPENCOACH_BACKEND_BIND` for a proxy in
Docker or the LAN), backend and frontend are read-only without capabilities, and Postgres is on a network only the backend
shares. `SECURITY.md` says what is and is not encrypted; `deploy/README.md` has the move for existing installs and disk
encryption. `ServerComposeTest` holds the defaults. Open: existing installs keep their old file until their host replaces it;
the owner's server has its own compose file in the homelab repo (BL-256). Second part, same day (BL-244, §1.2): `deploy/backup.sh` makes
one encrypted file of the database and the keys and puts it back, also on a new server; the recovery key is shown once and never
stored there. The unencrypted recipe is gone from the README. `tools/backup-test.sh` does it for real with the published images
(a check of `tools/verify.sh`). Third part (BL-245, §1.6): actions and base images pinned, every image scanned before it becomes
`:latest` and again each night, a signed statement of where it was built, weekly Dependabot pull requests in the private repo.
The first scan found fixable high or critical vulnerabilities in all four images: Tomcat goes ahead of Spring Boot (11.0.30), the
runtime images take today's packages, and the site moves from `nginx-unprivileged` (two months behind) to nginx's own image.
Fourth part (BL-248, §1.4): the image prepares the database in a short process of its own and then starts the server without the
database owner's password, on a login role that may only read and write rows. It comes with the image, so every install gets it
by itself. Tried for real: from the published image to this one with an old `compose.yml`, back again, and all of
`tools/backup-test.sh`. Fifth part (BL-249, §1.5), 2026-12-18: a "Veiligheid" page for admins in the web and the app, from
`GET /api/admin/security`: the connection (judged by the client itself), the database rights, the age of the last encrypted
backup (`backup.sh` notes its time in the database), the second step at login (not in OpenCoach yet) and the version. Each item
says "In orde", "Actie nodig" or "Onbekend" and what to do; it names no secret and claims nothing it cannot see. With it step 1
is done, so nothing in ADR 0046 blocks "live" any more. Open: an overview line, the state on the settings row and links to the
README (BL-301, BL-302).

## A UX team, and its first result on Vandaag (BL-206, BL-209; ADR 0014 S29-S32, v5 §13): built 2026-12-16 (retro 051)
Owner: an agent with a team, responsible for a better design, on the sources of Nielsen Norman Group and Laws of UX. `ux-lead` audits
one flow with three evaluators and the designer; the first flow was Vandaag (`docs/design/ux/2026-12-16-vandaag.md`). The owner said
yes to both questions (the reason directly under the advice; check in with one tap), and all five points were built for web and app:
- [x] A planned session that does not fit today says so in its own row: "Zwaarder dan je advies", or "Liever niet: je onderrug".
- [x] The main reason stands under the advice, in the first screen, and opens the numbers behind it.
- [x] "Normaal" means one thing, your range of 28 days; what differs from last week is called that.
- [x] The five words of the check-in are open on Vandaag: one tap is enough, no button that opens a chat. A failed save names the
  answer that was lost. Answers wait in a queue of the day, so nothing is lost by tapping fast or moving on; the newest knowledge wins (v5 §13.5).
- [x] After a failed refresh both stand there: that it failed, and how old the numbers are.
- The two clients share one table of 72 cases (`docs/adr/0014-today-line-cases.json`) for the sign and the reason. Backend and contract unchanged.
- App, found by the check after the fix: on a full day (a session and an open meal, check-in open) the charts in Eten and Gewicht give way first,
  then the reason, the advice last. On a normal or good day with both, the reason can still be lower down, in the why card.
- Accepted: on an iPhone SE the five words end 2 to 16 pt under the fold on the fullest day; a full reload of the web page can lose an answer that still waits.
- [x] BL-233 (2026-12-17): an answer about a sore spot that is not stored yet, or failed, stays on screen with "Opnieuw" on Vandaag, the spot
  page and the body page, also after leaving and coming back; in the app a spot answered "Weg" can be changed again under "Wijzig". App build 4.
- [x] Second audit (2026-12-17, retro 054): the check-in and the sore spots, app and web (`docs/design/ux/2026-12-17-check-in.md`). The card on Vandaag
  is good; the pages around it are not yet. Five plan items, four questions to the owner.
- [x] From that audit, built 2026-12-18 (the owner said yes to the plan and the four questions, 2026-12-17), web and app:
  - A new sore spot on the web opens with nothing chosen (BL-262).
  - The spot page and the body page can be read at the largest text size: the question, then its caption, one whole answer a row; "Eerdere
    keren" with short months (BL-260, part of BL-046).
  - A spot's question stays on its page after an answer, "Weg" too, so it can be corrected; "Opnieuw" shows that it sends and the focus
    moves to the stored word; a spot first reported today is not asked "vergeleken met gisteren" (BL-263, BL-261, BL-295).
  - From three sore spots on, one row answers them all ("Alle 3 opgeslagen"); it shows only what the spots show (BL-264).
  - "Er doet iets pijn" is in the check-in card, "Vraag je coach" in the list below it (BL-265); at large text the check-in stands directly
    under the advice (BL-210); the web page `/check-in` is gone and its address goes to Vandaag (BL-266); small ends (part of BL-268).
- [ ] Still open from it: BL-267, BL-268 (rest), BL-269, BL-296 to BL-298, BL-304 to BL-310. From the first audit: BL-227 to BL-232, BL-234.

## Gegeten en verbrand: what you ate next to what you burned (ADR 0022 F37, design D98): built 2026-12-17 (retro 053)
GitHub issue 11. On Gewicht one week of days stands where "De laatste 8 weken" was: eaten above burned, the difference in words ("420 minder"), and
on top the mean difference per day over the days that count (4 or more). ‹ › goes through 8 weeks; a tap on a day shows how much was burned at rest
and by moving. Web and app; the old chart stays on Dagdoel, and on Gewicht for who has no Garmin or logs no food.
- The server decides every difference. A day counts when it is over, the food is complete and Garmin has a value. Yesterday waits until the
  watch has uploaded today ("wacht op Garmin"), because last evening's number is too low. The target and what it learns did not change.
- No judgement in colour or words: eating less than you burn is not "good".
- [x] Same day, after the owner's first look (ADR 0022 F38): a Tuesday with 1,760 eaten and 4,085 burned said "niet volledig" although everything was
  logged, because half of a very active day is a lot. Now half of what the person usually burns is enough, and an open day that still does not
  count says why, with one button: "Ik heb alles ingevuld" (and back: "Er ontbreekt nog iets"). What the person says wins from the guess, also
  for what the target learns. Server (`V61__food_day_complete.sql`), web and app; the app part comes with build 5.
- [ ] From an incomplete day to its Eten page (BL-236); the same for who has no Garmin (BL-280); small ends (BL-242, BL-292).

## Mijn maaltijden: save a logged meal and log it again (ADR 0022 F36, design D97): built 2026-12-16 (retro 050)
GitHub issue 10: what she eats often had to be entered again every time. Now a meal on the day page can be saved under a
name ("Bewaar maaltijd", with ticks for what belongs to it), and Toevoegen has "Mijn maaltijden": pick one, choose
the meal of the day and the portions, done. "+" logs one portion at once; Zoeken finds saved meals too. A saved meal can be
changed (sizes, name, leaving something out), replaced under the same name, and deleted; what was already logged never
changes with it. Every user has their own list (max 100 meals). Web and app; the server side is `V60__saved_meals.sql`.
Side effect, for the better: changing only the meal or the name of an entry no longer rounds its size.
Owner, same day: not in Mealie by itself. Open:
- [ ] A button "Zet ook in Mealie" (BL-204); the coach logs a saved meal by name, and sharing one (BL-205).

## Guardrails for the backend, architecture and speed: first part built 2026-12-16 (retro 049)
Owner: built very fast, missing guardrails and good choices in the backend, above all architecture and speed.
- [x] Strata connected (project `opencoach`); the owner accepted twelve shards (`.tephra/tephra.lock`).
- [ ] Four of them say the opposite of this project (no Spring in `core`, one folder per feature): Spring Modulith, named
  interfaces, hexagonal layers per module, the transaction on the use case. The project wins until the owner settles it.
- [x] Architecture rules and SQL statements per read endpoint fail the build; what broke them already is listed and may
  only shrink (`module-boundaries.md` "Enforced by tests", `read-endpoint-queries.txt`).
- [x] BL-213: a push is claimed in a short transaction and sent after the commit; Garmin is asked outside it too (ADR
  0031 A13).
- [x] BL-214: `GET /api/workouts/{id}` from 60 to 15 statements on stub data.
- [x] The core by feature (ADR 0045), pilot `weight`: its ports and `WeightDirection` are its own, it is in no cycle any
  more. Two new rules: nothing new in `core/port`, and a feature's port that writes is its own.
- [x] BL-219: a call to Garmin, the language model or another system outside is refused while a database transaction is open.
  Nothing did it any more after BL-213. Found on the way: a check-in saved by a tap on a coach card started the new judgement of
  the advice before it was committed, so that could miss it; now it starts after the commit.
- [x] BL-216, the second feature: `feedback` has its own ports and is in no cycle any more (21 packages left in it, 112
  dependencies).
- [x] BL-216, the third: `journal` has its own ports, and only the journal writes the journal. Others read it through
  `JournalEntryQueries`; a stretch the body coach ticks off goes in through `StretchingJournal`. It stays in the cycle
  (111 dependencies) because it uses `workout`, `insights` and `body`.
- [x] BL-215: measured first. One connection per read request would save 2 to 5 ms, so it was not built. The time was in two
  reads of raw samples: Body Battery read every sample of up to 180 days for one value a day (and went through the user's
  whole history to find them), and the journal had Postgres unpack 17 days of heart rate. Now only the 90 minutes around each
  wake are read, and the heart rate comes as one array a day. Old and new in turns on 130 days of stub data, same answers:
  home 36 to 22 ms, dashboard 29 to 16, status 28 to 20, week 22 to 18, journal 16 to 6. Not measured on the real server (BL-270). Retro 055.
- [x] Nine shards from this work are in Strata (2026-12-17): the separation of users (three), secrets and errors (two), the
  Host/Origin filter, the budget of statements, the shrinking list for old violations, and a read that fetches only the samples it uses.
- [x] BL-271: more indexes do not help, measured with five years of made-up data (three tried: at most 5 ms, on small pages; the
  existing ones already start with the user and the date). What grew was "what works for you": it read every column of every
  day, and Insights read it twice. Now it has its own port with the six values it uses (`EffectDayQueries`), and one read for the
  insights and the journal together (`InsightsPageService`). Same answers on all 18 pages measured. With five years: insights 96
  to 47 ms, dashboard 60 to 45, status 66 to 54; with 130 days insights 10 to 6 (on the Mac, the median of 41 requests after a
  warm-up, one run per version; the pages that did not change moved up to 3 ms between the runs). What is left is the Body Battery around each
  wake, which the core needs for its rule (BL-270).
- [x] BL-216, the fourth: `insights` has its own ports, and `insights` and `dashboard` are in no cycle any more (19 packages
  left, 91 dependencies). The five daily values (`EffectMetric`) and the rule which morning follows an activity (`Mornings`)
  went to `dashboard`, which measures them. Only moves: no answer, query or rule changed.
- [x] BL-216, the fifth: `journal` is in no cycle any more (18 packages left, 85 dependencies). The list of body parts
  (`BodyPart`) went to `core/model`, as eight features use it. Only a move.
- [x] BL-216, the sixth: `route` (the map of a workout) is in no cycle any more (17 packages left, 83 dependencies). The
  heart-rate zone row went to `core/model`, next to the zone settings it stores; the two ports of the route backfill went
  to `sync`, which is their only user. Only moves.
- [x] BL-216, BL-317 and BL-217, the end (2026-12-23): no two packages of `core` need each other any more, and none of `app`. Every
  feature has its own ports, `planner` is split into the plan, the chat, the profile and the planner, and the old `core/port` is
  empty. The lists of known breaks are gone: the tests now allow none. Moves and small interfaces only: no answer, query or
  setting changed. BL-220 is decided: features go on sharing their models (ADR 0045 R4).
- [x] BL-218 and BL-221 (2026-12-23): the statement budget is measured with consent for Energie, a chat, own products and own
  workouts, and in the state of a connected person. That showed one read of the profile per workout template; it is one read now.
  Only the configuration makes a clock.

## A named brand is looked up in Open Food Facts, and you choose the product (ADR 0029 P5, P6): built 2026-12-16 (retro 048)
GitHub issue 9: the estimate did not use Open Food Facts. A description never did, and with a photo popular brands were
refused because one "light" or wrong entry made the results disagree. Now: a brand in the text is looked up (brand and
name only), the product that is called exactly that decides, a wrong entry is outvoted, and brands no longer show as
`xx:albert-heijn`. The sentence under Beschrijven and the privacy pages say so.
Owner, same day, on "pindakaas van de Lidl" and "kipfilet van de Jumbo": show whether it is the right product. The
confirm step now names the brand and the kcal per 100 g, "Ander product" opens the other products and the coach's own
estimate, and in doubt it says "Meerdere producten gevonden" with "Kies product" (web and app; the amount you set stays). Open:
- [ ] A fixed meal's estimate (Instellingen) has no choice of products (BL-201); small ends in BL-202 and BL-203.
- [ ] A real run with the owner's model: "boterham met Calvé pindakaas" must show "uit Open Food Facts".

## Checks on the laptop, CI once a night (ADR 0017 D3): built 2026-12-15 (branch t3/ci-lokaal-en-nachtelijk)
Owner: why so many CI runs, why do they take so long, and is checking on the laptop and going to main once not wiser?
Measured: 65 runs in one day from 20 pushes; 143 gate jobs since 2026-12-07 without one failure, 28 min each time on the
capped runner for what the laptop does in 6.5. Now: `tools/verify.sh` runs the checks that belong to the change before
main and keeps receipts, a pre-push hook asks for them, and CI tests main at night and publishes only when green. Open:
- [ ] First nightly run (2026-12-16, from 00:17): did it start, did it skip what had not changed, did it publish?
- [ ] Every other open branch merges main before its next push to main (the hook refuses a branch without the script).

## First beta feedback: a cheaper coach and the Perplexity form (ADR 0021 R49, ADR 0043 C19): built 2026-12-15
The first tester (Perplexity): the coach costs too much, "Sleutel aanmaken" opens nothing, 3.5 Flash-Lite cannot be
picked. The last two were one chain: the iOS shell dropped every web link but Garmin's, so there was no key, and
without a key the model rows stay closed without saying why. Now: the link opens; the form says the key comes first; the
Perplexity defaults are `google/gemini-3.5-flash-lite` + `perplexity/glm-5.3-flash` (typical month ≈ € 1.28 instead of
≈ € 2.67, and € 5.34 from 2027-01-01); Gemini models behind Perplexity think briefly, as on Google's endpoint; the chat
prompt starts with its fixed rules so that the provider's cache serves them; the measured cost counts cached input at its
own price. A stored connection keeps its models. Tapped through in the simulator (iOS 26.3, fixtures): the link opens
console.perplexity.ai from the settings sheet and from onboarding step 3; with a key the model list opens. Open:
- [ ] A new TestFlight build (the link and the form are in the app) and the server update; the tester picks the model
  again in Koppeling wijzigen.
- [ ] Real Perplexity key: BL-071. Not measured: what the cache really saves.
- [x] Second report, same day: a photo was refused with every Perplexity model. The server blocked photos for the whole
  host; its Gemini models now take them (ADR 0029 P4, server only). [ ] The tester's real photo: BL-071.
- [ ] Later: BL-197 (announce a known price rise), BL-198 (shorter recipe list in the context).

## Why there is no weight trend yet (ADR 0022 F24.10): built 2026-12-15 (branch t3/weging-trend-aantal-metingen)
Owner question from the app's Gewicht page: enough weigh-ins still read "Nog te weinig weegmomenten voor een
trend.". `GET /api/weight` now has `noTrend` (`FEW` | `SHORT` | `NOISY`), and app and web say which one it is: too few
weigh-ins, weigh-ins over too short a period, or a weight that moves around too much. The trend rule did not change.
The target page ("Zo leert het") still blames the count in the same situation: BL-192.

## What the coach costs per month (ADR 0043): built 2026-12-13 (branch t3/coach-kosten-schatting, retro 042)
Owner request: at the language-model link, show an average cost for using the coach. Every model call records its token
counts; Settings › Coach › Taalmodel shows "≈ € x per maand" (measured from the first call, else an estimate for typical
use), with a built-in price table (Gemini, OpenAI, Claude; 2026-12-13) and a price the person can enter in dollars. Open:
- [x] B1 + fix round, W1 web, M1 app, reviews, full verification (backend, web, mobile incl. iOS), stub smoke test, retro 042.
- [ ] Merge to main after CI; install the app on both household iPhones.
- [ ] Retro 042 proposals for the owner: P1 (builders run `*HygieneTest` + every class in a file), P5 (new CSS classes
  listed), P7 (deny `cat >`/`cat <<` in settings), P8 (raw-character rule for any non-ASCII test character).
- [ ] C14: after 30 days of the owner's use, compare the measured month with the typical-use estimate; amend `TypicalUsage`.
- [ ] Prices and `USD_TO_EUR` are dated constants: refresh when a provider changes prices (Gemini rise 2027-01-01 is in).
- [x] B1 re-check should-fixes: `firstRecordedAt` removed, the llama allowance has its own files, the "old rows →
  ESTIMATE" test (cleanup 1, BL-054..056; ADR 0043 C8 clause). `forConnection`'s 90-day read stays (BL-094).
- [ ] W1 design should-fixes: "$" unit, explain disclosure (BL-114).
- [x] M1 review should-fixes: placeholder UI test, `form-user-price` answer, debug start routes gated with `#if DEBUG`
  in Swift (cleanup 1, BL-016, BL-057; Kotlin-side launch reads: BL-183).
- [x] `backend/buildSrc/.gradle/` ignored and untracked (cleanup 1, BL-068).

## "Niet gegeten" for a planned or fixed meal (ADR 0022 F35): built 2026-12-13 (main 85be6a88, retro 041)
Owner report from the app's Eten page: an uneaten planned breakfast could not be dismissed. Now a quiet "Niet gegeten"
link (app: also an end-to-start swipe) marks it for that date; the slot shows "Niet gegeten · {name} · Terugzetten".
Backend V58 `food_meal_skip`, `PUT /api/food/days/{date}/skips`, `plannedMeals[].skipped`; coach reads leave it out.
Deferred should-fixes (review a7498af3a9708283e): all closed in cleanup 1 (BL-064..067): explicit failure without an
id, the copy row under the skipped line in both clients (ADR 0022 F35.5b/c sentences), web `skipped` required; the
slot heading is one semantics node (no extra VoiceOver stop; the iPad keyboard Tab stop is BL-184).
Not verified: a tap-through on a device (closes at the owner's first skip after the 04:00 server update).

## NOVA group and the day's ultra-processed share (ADR 0042): built 2026-12-13 (branch t3/nova-processing, retro 040)
Owner request: show per food item which NOVA group it is and at day end how much ultra-processed food you had. Every
estimate and scanned OFF product carries a NOVA group (OFF wins over the model; "±" for an estimate); the Eten day shows
"Ultrabewerkt eten" (share of the day's kcal from group 4, "minstens" while not every kcal is known); the group is
editable per entry and per fixed meal item. Open:
- [ ] Merge to main after CI; install the app on both household iPhones (with ADR 0041, devices were unavailable).
- [ ] Owner's real test: a photo of a plate with a can of cola on the iPhone (does the share look sensible?).
- [x] Cleanup 1 (BL-058..062): N21 tests and disabled-while-saving, app N22, the AX5 hyphen test now has a precondition
  (option 2 holds a soft hyphen and wraps), web forced-colors mark and N23 dimming at 0.6 in both clients, the comments,
  `nova` on the fixed-meal fixture, the 360 re-shot (light and dark, approved).
- [ ] Untested ADR line: "a pick keeps focus on the picked option" (app: only a stable node; check with VoiceOver; BL-085).
- [ ] Later (v2): a week view of the share, the coach naming it (O1: not in v1), NOVA on search results before saving.

## Vitamins and minerals on food (ADR 0041): built 2026-12-13, on main cbb849ef (retro 039)
Owner request: vitamins and minerals on food from a photo. Every estimate (photo, describe, coach chat), Open Food Facts
products with label values and fixed meals now carry fibre, 11 vitamins and 9 minerals per item; the Eten day shows a
"Vitamines en mineralen" section with % of the EU label reference ("minstens" when not every item knows a value). Open:
- [x] Merged to main after CI (cbb849ef, publish green). [ ] Install on both household iPhones (CoreDeviceError 4016:
  devices unavailable; waits on the owner).
- [ ] Owner's real test: a photo of a plate on the iPhone with the real coach model (do the values look sensible?).
- [ ] OFF keys not yet seen in a real product: `vitamin-a` (retinol vs RE), `vitamin-pp`, `vitamin-b9`/`folates`
  (ADR 0041 V14 note).
- [ ] Should-fix (deferred, review A1): item rows use a client copy of the §1 units/references; a later §1 change
  updates both clients with the server.
- [ ] Possibly flaky: app `MicrosSnapshotTest` day-none failed once with NotDrawn, passed on rerun unchanged (retro 039);
  passed its one observation run in cleanup 1 (BL-063).
- [ ] Proposal (design review W1, not ruled): at >= 2200 px put the section in its own column next to the meals.
- [ ] Later (v2 ideas): micros for Mealie recipes and own products; a weekly view; the coach reading micros (V11 now: never).

## Perplexity as a coach model (ADR 0021 R48): built and live 2026-12-12 (main 8c78edeb, retro 038)
A "Perplexity" kind in Settings > Coach > Language model (web and app) for a non-IT user: paste a key, save. It uses
Perplexity's Orchestrator API through the existing OpenAI-compatible adapter; no server change. Open:
- [ ] Real-key test (owner, after the build; R48.5): link, week draft, coach chat with a tool round, and a call on an
  empty balance, for `google/gemini-3.5-flash-lite` and `perplexity/glm-5.3-flash` (the defaults since R49).
  Replace a failing default in R49.1.
- [ ] What an empty balance returns (402?), then a plain "add credit" message if it is not one already (R48.4).
- [x] Photos through Perplexity: on for its Gemini models since 2026-12-15 (ADR 0029 P4); a real photo is in BL-071.
- [ ] Install the app on the test phones.
- [ ] Owner decision: deny `gh run watch` in `.claude/settings.json` (retro 038 P3, deferred).

## Text drawn on text: check and fix round, 2026-12-09 (main 6a1ba8c5; retro 032 item 10)
Both clients now report overlapping text (app `<shot>.overlaps.txt`, web `OVERLAP` line; verification.md "UI layout").
Fixed: AX5 sheet bars (one `GcBarRow`: title under the row when it does not fit, actions stacked with space when both do
not fit, reading order cancel/title/save), the notify device title, invisible toggle and check-in lines out of
VoiceOver, the web date separator. Open, small:
- The web phone date gap is 0.85em now: some long dates ("Zaterdag 1 december", "Zondag 30 december") wrap the
  "Bijgewerkt" part to a second line at 393 (the designed fallback); the phone `.v3-top` gap 8 to ~4 px would keep them
  on one line (a design call).
- Detector false positives to teach it: a non-full-screen dialog over page text (energy-day outlook and battery-flow on
  iPad, moment-effect "+2" x "Weet ik niet" unopened), content under a pinned action bar (plan-week-draft "Neem dit
  plan"); plan-chat-off "Eerdere berichten" x a bubble not looked at yet.
- notify/device-on has no iPad snapshot.
- The stacked AX5 bar on a real phone with VoiceOver: reading order is pinned by a JVM test, not yet heard on a device.

## App keyboard on Apple Intelligence iPhones: fixed 2026-12-09
Owner 2026-12-09 (screenshot, Eten > Toevoegen > Beschrijven): the keyboard did not appear, with the floating
Writing Tools button over the field and Foto. Not reproducible on the iOS 27.2 simulator (no Apple Intelligence). Fix:
every Compose text field passes `KeyboardOptions.withGcIme()` (`mobile/ui/.../platform/ImeOptions.kt`), which turns
Writing Tools off on iOS (`UIWritingToolsBehaviorNone`); `ImeOptionsTest` guards that every `keyboardOptions` goes
through it. The owner confirmed the fix on the phone. Lesson: a keyboard bug the simulator cannot show needs the phone;
the simulator lacks Apple Intelligence.

## OpenCoach: new name, self-hostable, open source (ADR 0039): IN PROGRESS 2026-12-08, ahead of the backlog
Owner 2026-12-08: name OpenCoach, AGPL-3.0, public docs cleaned (not left out), start now.
- [x] Phase 1: visible rename (web, backend texts, app incl. display name and permission texts); README/mission/
  CLAUDE.md. Images: owner made `opencoach-backend`/`-frontend` public 2026-12-10; the server compose
  (on the owner's server, with a backup copy) and `deploy/compose.yml` run them, and CI
  publishes only the new names. The old `garmincoach-*` packages stay on ghcr (last build = the switch); the owner may
  delete them. Compose project, container and volume names stay `garmincoach-server-*` (the data volumes hang on it).
- [x] Logo: Gemini variation 4 (open C + forward wedge), redrawn as SVG in `frontend/app/icon.svg`, the sidebar/login
  mark and the iOS app icon; brand files in `docs/design/brand/`. Open owner questions: shorten the "1"-like stem? a
  simpler 16 px tab icon? Tangerine was previewed and dropped; the owner chose Floodlight & Cobalt (V5-3 below).
- [x] Login with the big mark and a one-time entry animation, web and app (owner 2026-12-10: the old login was dull; the owner
  approved the mock-up; spec `docs/design/brand/login.md`; retro 035).
  - The app has the OpenCoach mark in `accentText` and the real `GcButton` Primary. The checking screen shows the
    standard spinner instead of the cairn.
  - The first-login password screen paints its own canvas: before, dark mode showed light text on white.
  - Open:
    - Watch the intro on a phone (checking then login on a fast server; the ghost's cut-off at the Dynamic Island) and
      check that the password field scrolls above the keyboard (the form sits about 110 pt lower).
      Also check the first-login screen's ghost under the native bar, which a JVM snapshot cannot show (no insets).
  - Leftovers fixed 2026-12-10 (at the owner's request):
    - The web intro plays once per tab session: a `sessionStorage` flag and an opt-in `oc-intro` class set before
      first paint.
    - The app's first-login password screen carries the brand block and ghost.
    - `tools/fixtures/logged-out` serves /login.

## V5-3 "Floodlight & Cobalt" colours (`docs/design/v5/v5-3-floodlight-cobalt.md`): DONE 2026-12-09 (main 55ac4006, retro 034)
Owner chose Floodlight & Cobalt with volt (2026-12-08). Three steps, each on web and app together.
- [x] Step 1: canvas (slate neutrals, volt accent with `#3D5C00` light link, Flare/Pulse retuned). 8e8d19f6.
- [x] Step 2: day ladder + hero focus rule. 4f7459e5 (web), f5c43877 (app), review fixes 48fda161, 14dfc768.
- [x] Step 1b "Ink & volt" (owner 2026-12-09: the green was too extreme on white): light Primary and selected tab
  are an ink fill with the theme's hue as label (spec §2.5). Web 54a1227d, app c4c362ee; reviews passed, fixes
  (web Energie Primary `.en-primary` is now a real Primary, comments) in the follow-up commit. Deferred from 1b:
  - The Kleur swatch control differs in form (web: dot above label in one track; app: separate pills, dot left).
  - No snapshot or screenshot shows the pressed state (#2A303C); `tools/screenshot.mjs` cannot emulate `:active`,
    `:focus-visible` or `prefers-contrast` (its D6 Primary count now includes `.en-primary`, retro 034).
  - Test-writer task (retro 034 P2): one exported Primary selector list used by `look.test.ts`,
    `componentLook.test.ts`, `FoodDay.test.tsx` and `tools/screenshot.mjs`, plus a guard that every button rule with
    `background: var(--accent)` belongs to it.
  - TodayRedesignTest pins the dark Primary by mean luminance < 0.3 (label length moves it); compare against the
    outline capsule instead.
- [x] Step 3: data tones + mapping + tints. Web d717df4e, app 5e6b3f48; review fixes 07aa5c16 (rulings: list-row
  rule, data words in ink), 0e64e61f (web), f86a03f2 (app). Owner to judge on the phone: dark Goed day has about 8
  lime/volt items above the fold (option: Eten tile on `surface` in dark); spec §9 also lists tritanopia lime/cyan
  and the lime zone 4–5 bars on Workout detail.
- Deferred should-fixes from the step 1 reviews:
  - iOS `stoneBg` (`GarminCoachApp.swift` L90) and the `AccentColor` shell tint ignore Increase Contrast and the app's
    "Grote letters": a #0B0E14 nav bar over a #000 Compose canvas in dark IC. Cosmetic; predates V5-3.
  - Web text-button focus ring hugs the glyphs ("Zelf invullen"): add an outline-offset. Predates V5-3.
  - Web vitest time-outs under load: each full run fails a different few tests on the 5 s default (FoodAdd,
    FoodMacroEstimate, CoachHidden, Weight…), also with one worker. Not colour-related (reviewer: no import path from
    the step 1 diff). Confirm on the parent commit, then fix the slow tests or their waits.
  - App snapshots have no Flare/Pulse/IC/large-text state in the suites the lead ran; run `EnergySnapshotTest`'s
    Weergave variants in the step 2 review.
- [x] Phase 2 (2026-12-10, rulings `docs/adr/0039-phase2-rulings.md`): `OPENCOACH_*` env names, `GARMINCOACH_*` read
  as fallback with one WARN line at start (`OpenCoachEnvironment`); image SHA `OPENCOACH_BUILD_SHA`; texts, web and app
  copy name the new names; `deploy/compose.yml` reads all of `backend.env` (`env_file`), the zone is required and the
  feedback repo has no default; `server.env.example`, `deploy/README.md` (generic, backups, restore, coach model and the
  health-data warning; the maintainer's own setup at the end) and a README quick start (stub first). The coach was
  already off-and-says-so without a model (R8). Open:
  - Done 2026-12-10 (the owner asked the lead to do it): the live server runs the new `compose.yml` with the phase 2 image (backups
    `docker-compose.yml.before-phase2`, `backend.env.before-phase2`; `backend.env` gained
    `OPENCOACH_FEEDBACK_GITHUB_REPO`, its zone line was already there). Checked: healthy, web 200, API 401 without
    login, zone Europe/Amsterdam, login role, feedback on. Its `backend.env` still uses `GARMINCOACH_*` names (one
    WARN at start; renaming is optional).
  - Phase 3 (R9): image home, `tools/run-local.sh` Amsterdam default, dev-only `GARMINCOACH_*` switches.
- [x] Phase 3 (rulings `docs/adr/0039-phase3-rulings.md`): the public tree is ready in the private repo, 2026-12-10;
  public at `limitlessrange/opencoach` since 2026-12-11 (one commit from `695398a0`; CI green incl. publish).
  - Done: the Garmin spec is fetched from Garmin's docs at build and pinned by checksum (never committed); docs,
    specs, ADRs and retros neutralised (no names, family or health details of real people, no paths or server
    names); tests use a fictional user; private-only paths are export-ignored (`.gitattributes`);
    `tools/public-check.sh` + the `secrets` workflow (gitleaks, deny-list, no spec, size); CI picks GitHub runners
    in a public repo and the self-hosted one only in the private repo; images in the repo owner's namespace;
    `deploy/compose.yml` defaults to `ghcr.io/limitlessrange` (`OPENCOACH_IMAGE_PREFIX`, `BACKEND_TAG`,
    `FRONTEND_TAG`); LICENSE (AGPL-3.0), NOTICE, CONTRIBUTING, SECURITY, issue and PR templates. Verified on the
    tree: backend 5037 tests, web 4001 + build, app 4224 + iOS link, public-check passed, stub stack from the archive
    healthy.
  - Before the owner's server takes the new `compose.yml`: `OPENCOACH_IMAGE_PREFIX=ghcr.io/<owner>` in its
    `backend.env` (`docs/private/own-server.md`).
  - T9 done 2026-12-11: `limitlessrange/opencoach` (the owner's org for all side projects) from `git archive`, exercise
    photos included; private vulnerability reporting, fork-PR approval and secret scanning with push protection on.
  - The `opencoach-backend` and `opencoach-frontend` packages are public (anonymous pull checked 2026-12-11; the org
    first had to allow public packages under Settings > Packages). Later syncs: a new commit in the public repo from `git archive` of private `main`, after `tools/public-check.sh`.

## V5-2 "Floodlight" colours (docs/design/v5/system.md): built 2026-12-08 (web, app; retro 032)
Owner 2026-12-07: v4 too grey; the owner asked for sporty and bright. V5-2: emerald for "goed", gold Body Battery, volt accent only on
controls, colour mode and accent per user (`/api/display`), the Today order with the verdict first, the floating phone
dock and web parity with the app after the Gemini round-3 check (`docs/design/v5/audit-2026-12-08.md`). Owner choices:
parity first, then land; Secondary is a 1 pt `edge` outline (disabled: `hair`). **Deferred:** the value repeated in
the Herstel/Presteren/Slaap card subtitles; the app Eten tile height; the key in the empty Gewicht frame; the Insights
chip look; holes in the wide domain grid (web Presteren column gap, S11); the stub fixtures' history ends 2026-11-22
while the status date is 2026-12-01 (web Slaap "7 u 50" vs "6 u 21"); the raw NBSP in `VerdictHeader.tsx:271`
(`{" ›"}`, rewrite with `String.fromCharCode(0xa0)`), then turn on ESLint `no-irregular-whitespace` with all skips
off so the web gets the NBSP lint the app has (retro 032 P7); the heavy `.en-secondary` Energie outline (kept per ADR 0034);
app tests for the Forms.kt confirm/StepButton/CommitCapsule edges; the ComponentGallery `OutlinedIconButton`; the
coach-off proposal card; the /coach composer "Foto" position; fixtures `vandaag-large` and `weight-empty` in
`tools/fixtures`; the lone date-stepper "<" on the app Eten page. **Not done:** the install on a family member's iPhone
(not reachable on 2026-12-08).

## Composition charts that explain themselves (ADR 0038): built 2026-12-08 (web, app; retro 031)
Owner 2026-12-08: the charts lacked a line and the dots made them unclear; the owner approved a mock-up. ADR 0038: a running average in the `weight` hue on every chart (dashed over gaps > 14 days), a solid start
level, filled dots, the change in the header ("+1,1 kg sinds 14 sep"), dates and a legend once, the change spoken; the
range caption is gone. Also the weight mini and the 8-week weight line follow the `weight` hue and the filled dot.
**Deferred:** drop `fatLine`/`muscleLine` from `GET /api/weight` at the next change of that body (unused by the
clients); web `vector-effect: non-scaling-stroke` on the chart strokes for 320-360 phones; a dark variant of the
weight-charts snapshots; a pixel test of the app WeightMini and 8-week canvases (today style constants used by the
draw call); the dates row under the charts keeps a plain space (`softWrap = false`). **Owner 2026-12-09:** the UNCLEAR
sentence next to "+1,1 kg sinds 14 sep" is fine as it is; the Garmin-only goal question became ADR 0040 (below).

## The app's goal, and a hint when Garmin still has another (ADR 0040): built 2026-12-09 (backend, web, app; retro 033)
Owner 2026-12-09: show the profile goal, and tell the user to update it in Garmin as well.
ADR 0040: `garminGoalKg` in `GET /api/weight` (replaces ADR 0037 G4), a footnote "In Garmin staat nog {kg} kg. Pas je
streefgewicht daar ook aan." under Streefgewicht on Gewicht and in the coach settings (web, app) when the two goals
differ; the app Gewicht page shows a Garmin-only goal like the web does. Installed on both iPhones 2026-12-09.
**Deferred:** the app profile form still draws both goal notes with a fixed 16 dp inset (use `GcListNote`); the web
note is not screenshot in `data-display="large"`; no UI test with differing goals and a GARMIN source (the helper test
covers it); the `docs/design/v4/week-coach.md:482` goal-field text names only the Garmin-only note.

## Composition charts and the app's goal (ADR 0037): built 2026-12-07 (backend, web, app; retro 030)
Owner wish 2026-12-07 (screenshot of Gewicht): graphs for the other measurements too (fat, muscle and water, as
separate charts), and the goal set in the app should win. ADR 0037: three small charts (Vet, Spieren, Vocht) under the
readout lines, Vet and Spieren on one shared kg scale (D10), a Vocht line, body water stored per weigh-in (V54), and
the profile goal wins over Garmin's everywhere (G1; this moves protein, the carb reference and the fuel reference to
the app goal when both differ). **Deferred from the reviews:** derive a trend line's `toDate` from the slope instead of
recomputing the 28-day window (`BodyComposition.kt:123`; equal today); fully qualified names inline in three backend
tests; the redundant `data &&` guard at `WeightView.tsx:228` (TypeScript cannot narrow through `comp`); the app caption's
`maxLines = 1`/`softWrap = false` (D12) and regular weight (D14) are snapshot-only; the web and app x-domain fallback
without weight points is untested on web. **Deferred from the design review:** chart captions do not follow Dynamic
Type (as "doel 90"); the minis and charts are 320 dp wide on iPad (widen them together later); one brand accent for the
series once the v5 colour round lands; "en vocht" is out of the no-water STEADY sentence since 2026-12-24 (#183, ADR 0036 D10); the Garmin-only Streefgewicht row: ruled in ADR 0040 R5 (the app shows it too).

## Body composition on Gewicht (ADR 0036): built 2026-12-07 (backend, web, app; retro 029)
Owner wish 2026-12-07: weight should take all measurements into account, since a gain always looks bad but may
not be. ADR 0036
adds fat and muscle trends and a neutral verdict of where the 28-day change sits, read against the chosen direction,
on Gewicht (web and app) and in the coach context. Tasks W0 (words, lead), W1 backend, W2 web, W3 app (ADR 0036 §13);
words signed off (D1-D9). **Deferred should-fixes from the W1 review:** a Spring end-to-end test that
`WeightConfiguration` wires the profile direction into `composition.course` (seed the gain-mixed readings + LOSE,
assert DIFFERS; low risk: the two lambdas have different types); drop the vacuous first half of
`WeightCompositionJsonShapeTest` "the response types print no value"; optional `ChatTools.call(GET_WEIGHT_TREND)`
assertion on `composition.verdict`; optional stub test that the 28-day verdict is a LOSS_* code. **Deferred from the client reviews:** web
`composition.ts:30` formatting (`const DOT =` spacing); the app steady-fat-up snapshot uses `plan-profile-hold`
instead of a byte copy of `tools/fixtures/food-hold/GET_coach_profile.json`; one clean rerun of the app
`mergeDescendants` mutation alone; design nits (web foot at `--fs-meta`, app composition sentence ink vs the trend
sentence's ink2). **Deferred (lead ruling L3):** short-term explanations of a jump (after hard training,
carbohydrates, salt or poor sleep the scale reads water as weight and as muscle): a day-level hint needs its own
rules and is out of this round. Also deferred: fat and muscle lines in the weight chart (ADR 0036 "Rejected").

## Lichaam, Gevoel, Hoofd in Energie (ADR 0035): web and app built 2026-12-07
Owner wish 2026-12-07: the three parts from an existing energy method, with better questions. Spec
`agent-os/specs/2026-12-07-three-batteries/` (shape with the owner-approved statements, plan BT0-BT5); design
`docs/design/energy/batteries.md`; rulings ADR 0035 §7.9 B1-B9, §6.1, §8.

**What landed (plain words):** the daily "Hoe moe" question is replaced by nine short statements (one fixed and two
changing ones per part, the same mix for a date everywhere) plus the over-limit question, one per screen. Each part gets
a 0-100 score from the person's own answers; the Energie screen shows three rows; old days show "Moeheid: …". "Wat je
ziet in je gegevens" compares what they did with each part's score (samenhang, geen oorzaak). Consent moves to `energie-2`: everyone
with Energie agrees once more. Every Energie write now waits for a running wipe and then answers 409.

**Before the deploy (owner):** tell the Energie users that Energie asks for their agreement once more. **App (BT5, landed):** the
same card, flow, old-day line and pattern sentences; the app posts its own `energie-2` and shows only
`energy.consent.changed` (B7); an app build older than BT5 cannot save the old check (410), so install the new build.
Retro 028 applied (`docs/retros/028-three-batteries.md`); its Y1 (heavy-job lock script) is dropped: retro 029
found the `ps` gate blind to the Gradle wrapper, which explains both races (retros 027, 028); a lock only if an overlap
recurs with the fixed gate. **Deferred:** a short
version (anchors only), a moment saying which part it charges or drains, a `-large` variant of the battery fixture
scenarios and a Gisteren fixture with batteries (design review), "Verder" below the fold at 16:00 with large text when the
outlook row shows (design S2, documented), `focusNext` module state in `BatteryCard` (BT4c), ADR 0019 U22 and ADR 0031 §5
notes for the two new tables and never-list words. From the BT5 reviews (app): no hairline above the old block (design
N7); about 100 pt of empty reserve under one-line statements on iPad, and VoiceOver hiding the sidebar while the flow is
open is unchecked (N10); the B10 re-read is dropped when a moment write is in flight and nothing reads again until the
next poll, none on yesterday (both clients, rare); `RuledText` belongs in a shared components file; VoiceOver not verified
on a device.

## Energie: energy balance for people with limited energy (ADR 0034): TOP PRIORITY, built 2026-12-07
Owner wish 2026-12-06 (a Whoop replacement for energy level, for people with limited energy). Spec
`agent-os/specs/2026-12-06-2242-energy-balance/` (wish, shape, plan); design `docs/design/energy/`; rulings ADR 0034 §15
D1-D18.

**What landed (plain words):**
- **E1:** Garmin is asked for a finer Body Battery curve (`chunks=96`), and the app keeps its own timestamped latest
  value. A values-free log line shows how many points Garmin really sends (the feasibility question).
- **E2-E6 (server):** the Energie switch with consent and a yes/no heart-rate-medicine question, large text and start
  screen per person, a wipe button, a 15-minute pull for Energie users, one-tap moments and own activities, a daily
  tiredness check, the day view against the person's own normal, and a push when energy crosses below their limit
  (once a day, never at night).
- **E7-E8 (web):** the design, the settings and consent screens, large text across the whole app, and the Energie
  screen (number, simple chart with moments, log with undo, check, yesterday).
- **E9-E10 (Whoop part):** a morning outlook from the person's own baselines, the effect of each moment on the curve
  against the usual change, and "Wat je ziet in je gegevens": patterns shown as co-occurrence, never as cause.
- **E11 (app):** settings, consent, large text and the Energie tab in the iPhone/iPad app (E11a). The Energie
  screen and insights in the app (E11b) follow.

**After the first deploy (owner):** the server log line `Body Battery report: chunks=96, … points per day …` answers
whether Garmin gives a finer curve. It does (2026-12-24); plan E1b, the re-fetch of the history, is not run (#117). Energie
users install the web app on their iPhone home screen AFTER this deploy (the start address changed to `/?launch=1`).

**Owner decides later:** week report (PDF/print), family view, share link. **Deferred:** the backend sends the own
category's icon on pattern items (now no icon); the shell tab label is 11 px at normal size (retro); a mobile CI job;
managing own activities (rename/delete, "Eigen activiteiten · n van 5", design §6.3) in the app (the web has it since
2026-12-07); a wheel time picker in the app's moment sheet; the iPad sidebar label at large text; a simulator
walk and a device check of the app (VoiceOver, keyboard, poll); the web's raw no-break spaces in `lib/food.ts`,
`lib/planWords.ts` (retro 026); app: a `Tab.visible` test (Energie on, compact or not), the stale "⌘1-5 follow this
order" comment above `enum class Tab`, and `ShellChordUITests` ⌘ expectations with Energie on (review of 3fce2f67).

## Onboarding and functions (ADR 0033): DONE 2026-12-06
Plan: `docs/design/onboarding/plan.md`; rulings E1-E64; fix lists `docs/design/onboarding/o3-fixes*.md`, `o4-fixes.md`,
`o5-fixes.md`; retro `docs/retros/025-onboarding.md`.

**What landed (plain words):**
- **O1/O2 (server):** per-person switches for Weekplan, Eten and Gewicht ("Uit" hides and silences, never deletes);
  existing users all on. Without a Garmin: a day advice from the check-in only, manual weight, a calorie start from body
  data, manual workouts.
- **O3:** the no-Garmin screens on web and app.
- **O4:** Instellingen › Functies (switches with their price and reason), tabs / `+` / Vandaag parts / pages of an off
  function hidden, Meldingen without hidden kinds, the consent card composed from what goes ("Staat uit"), "Ik heb geen
  Garmin"; the web's first paint from a `gc-fn` cookie.
- **O5:** the first-login flow (Welkom, Garmin, Functies, De coach) at `/welkom` and as a full-screen cover in the app
  (iPad two columns with a live Vandaag preview), resumable on any device; the first-sync strip in the flow and on
  Vandaag; Vandaag during the first sync ("Je eerste advies komt eraan", no fetch button, honest empty bars). Walked on
  the stub stack (simulator: every step write, native back, finish → Coach tab, no flow after finishing, resume; web
  resumes the app's step).

**Owner checks on the iPhone:** Instellingen › Functies (Eten uit: tab and `+` go); in Beheer a new user → the flow.

Deferred should-fixes and nits from O4–O5 (with reason):
- The step-2 preview shows the `fn.example` Gepland row ("Voorbeeld") even when the person has a real plan for today
  (seen on the stub owner); show it only without a plan.
- App: no UI-level test for the single first-sync poll job and for the key form's LEAVE outcome; the key label is not
  flush with the fact labels; the iPad preview's Eten/Gewicht lines use the short `fn.part.*` words, not the readouts'
  real empty words; `status.fetch.failed` has no app word (it reuses `settingsWords.syncFailed`).
- Web: the hand-derived `PUT_functions_*.json` fixture answers and the derived coach-profile/food/strength/garmin-connection
  files should come from backend shape tests; E58 leaves a PUT answer that is not applied (out-of-order server
  handling) without a done line.
- CONNECTED, never synced and the first sync not active (e.g. 503 DISABLED) shows nothing on Vandaag (ADR §4 limits the
  strip to `active`).
- `chat.empty` / `chat.intro.body` mention parts that can be off; web `garmin.fact.revoke` / `nogarmin.later` say
  "Instellingen › Koppelingen" until the key card moves (ADR §14).
- Later (ADR §14): `backfill.active` on `/api/home`; the Garmin key card in `/settings/koppelingen`.

Deferred should-fixes and nits from O1–O3 (with reason):
- A GARMIN-basis REST call: the app shows PATTERN avoid rows next to `restAvoid`, the web only `restAvoid`
  (pre-existing since 2026-11-23, `StatusText.kt:491-499` vs `frontend/lib/status.ts`); ADR gap, rule and align.
- E46's readout join (dot, no-break space, "zelf ingevoerd") can wrap with the "·" starting the line; designer prefers the no-break
  space before the dot (architect's word call).
- Old typed U+00A0 in frontend code/tests from before O3, and the Vandaag journal door's text "›" (`CheckInPanel.tsx:128`).
- `tools/words.mjs --check` reports drift for ADR 0021 §10 in `PlanDict.kt` (pre-existing; re-copy or find the hand edit).
- Parity tests of ADR 0021/0023/notify don't decode `\uXXXX` (fine until a row there gets an escape).
- Core data classes ManualWorkout/ManualWorkoutDraft/ManualWeighIn have default toStrings with title/kg (no log prints
  them; the endpoints' wrappers redact); a DataAccessException detail could log a title at ERROR (only reachable by a
  forced DB error).
- A CONNECTED fixture scenario with manual rows (web) for the delete-confirm screenshots.
- Test-order helper: any new data table must be added to `ALL_DATA_TABLES` and to `CrossUserData.seedB`; truncate only
  via `truncateData` (support/TestFunctions.kt).

## Batch 10 (fixed-meal items get their macros from the coach, 2026-12-07): DONE
Brief `docs/design/v4/batch10.md`; ruling ADR 0022 F34 (owner answers Q1 (a), Q2 (a)). On main c2e428e0, CI green;
stub smoke OK; retro `docs/retros/027-usage-batch10.md`.

**What landed (plain words):** in Instellingen › Coach › Vaste maaltijden (web and app), an item without protein,
carbs or fat says what is missing ("105 kcal · alleen calorieën") and offers "Laat de coach schatten". A tap fills only
the empty values, keeping the item's known kcal as the truth; nothing is stored until Opslaan, and from then on every
log of that meal carries the macros. The server sends the model only the item's name and amount
(`POST /api/food/estimate-macros`, stateless). Entries already logged keep their numbers (owner Q1 (a)); the editor
gets no macro fields of its own (owner Q2 (a)).

**Final verification (merged tree):** backend core 2509, garmin-client 155, garmin-stub 212 + scenario 62, app 1929 +
scenario 5; web 3637 tests and build; mobile shared jvm 1573 + iOS 1531, ui jvm 592 + iOS 6 (iOS targets linked).

**Open items:**
- After the deploy (counts only, owner's consent): the owner's fixed-meal items with a null macro in
  `coach_profile.fixed_meals`, before and 7 days after.
- Not run: a simulator walk of `fixed-meal-gap` on the app; the amount-field focus after a silent removal and the
  link's single-node semantics have no app test of their own.
- Design nits: app AX5 the unit wraps from its number ("koolhydraten 38" / "g", `FixedMealPages.kt:273-274`,
  pre-existing since 29f87913); app error line uses ink instead of ink2 (`FixedMealPages.kt:264`); the app's
  estimated/error lines start at 16 dp vs the preview line at about 4 dp.
- Web nits: an empty `role="status"` line per eligible item; an error line with `role="status"` that also takes focus
  may be read twice (same in `Entries.tsx:479`, fix both together); "vet 0 g" for 0.4 g (existing `previewText`
  rounding).
- Not revert-checked: web unknown-availability and unmount tests; app failed-Opslaan test.
- The mobile full build ran out of heap on `linkReleaseFrameworkIosSimulatorArm64` with `--max-workers=2 -Xmx6g`; it
  passed with `--max-workers=1`.
- ADR 0022 F15.4's last sentence and F15.6 describe the old single summed entry (superseded by F21.1); rewrite in
  place.

## Batch 9 (the owner's real use, 2026-12-06): DONE
Source: `docs/private/2026-12-06-usage-analysis.md`; brief `docs/design/v4/batch9.md`; rulings ADR 0022 F31-F33,
ADR 0001 A2, ADR 0023 R4-R8, ADR 0021 R47, ADR 0027 N6, ADR 0025 A24, ADR 0031 A12, design D95-D96. On main 53b8347d.

**What landed (plain words):**
- **U-1 Eten follows real use.** Eten › Toevoegen now reads Gepland · Beschrijven · Zoeken · Snel and opens on
  Beschrijven when no meal is waiting (it opened on Zoeken, which is used least); an unlogged fixed meal is the
  first row of its meal; "Maak dit je vaste …" no longer shows next to an unlogged fixed meal. An item with unknown
  protein, carbs or fat (QUICK or estimate) has "Laat de coach schatten" in its editor: the coach splits the item's known
  kcal over the empty fields, and nothing is saved until Opslaan.
- **U-3 Fewer useless Garmin calls.** The Garmin food log, empty for every user ever, is fetched once a day (5 requests)
  instead of about 4 requests every run, until Garmin food shows up again; "Sync nu" always fetches it. A restart within
  30 minutes of a finished sync no longer runs a full sync.
- **U-4 The phone calendar push.** The cause: the phone kept its calendar source under the old server address, so after
  the address changes (12-01 `.local`, 12-02 the owner's server) it stopped pushing without a trace. The app now finds its
  own source again when the server lists it. A push the server refuses now shows "bijwerken mislukt" on that source.
- **U-5 The feel where the owner is.** The daily note asks once, at most one question a day, how a workout of today or
  yesterday without a feel went; a reply in the chat becomes a card that saves only "Ging goed" or "Zwaar".

**Final verification (merged tree):** backend core 2341, garmin-client 151, garmin-stub 202 + scenario 62, app 1800 +
scenario 5; web 3272; mobile jvm 1957 + iOS 1373. CI green on the branch; main reused the green run and published.

**Open items:**
- ~~Owner: turn the U8 flag off (the one-voice count, ADR 0021 R43).~~ Done 2026-12-07 by the owner; the running
  backend reads `GARMINCOACH_ONE_VOICE_CHECK=false`. B12 is closed.
- ~~Owner: install the new app build on the iPhone and open it (U-4).~~ Done 2026-12-07: the read-only check shows
  the DEVICE source OK, fetched 2026-12-07 (it was stuck at 11-30).
- **After 7 days (U-3):** `SELECT trigger, count(*) FROM sync_run WHERE started_at > '<deploy>' GROUP BY 1` and the
  backend log's `Synced FOOD_LOG` lines (counts only), to confirm the drop.
- **After 14 days (U-5):** the owner's `activity_feel` count for workouts since the deploy; then decide on one-tap
  buttons under the note (owner Q6).
- **The week planner rework** (analysis item 13; the owner chose to set it up again): a separate shaping round.
- ~~Next batch: the fixed-meal editor asks the coach for an item's macros.~~ Done in batch 10 (below). Correction: a
  PLANNED entry's PATCH recomputes from the entry's own per-serving values (`FoodService.recomputedRecipe`), not from
  the fixed meal; the effect is the same.
- S3 (designer sign-off, existing): the feed line joins its parts with plain spaces, so at 320-390 px a wrapped line can
  start with "· we gebruiken" (the batch-4 anti-pattern "a list separator starting a wrapped line"); a no-break space
  before " ·" in both clients' feed lines, every feed error, not only `PUSH_REJECTED`.
- S4 (designer sign-off, existing shared row): a dismissed FEEL (or WORKOUT_STATUS) card shows its line ("Ging goed")
  above `action.dismissed` "Niet gedaan."; a per-kind dismissed text is a later word change in ADR 0025.
- The three designer standard entries and the words-brief process note were applied in retro 024
  (`design-anti-patterns.md`, `delegation.md` Words rule).
- Code should-fix (retro 024): one shared forbidden-word list for `BodyDataPrivacyEndToEndTest`,
  `DataMinimisationEndToEndTest`, `ManualEntriesLogPrivacyEndToEndTest` and `HubToolsTest.PRIVACY_FORBIDDEN` (a copy that
  can drift), also covering context keys (not only tool schemas) and every function subset.
- Nit 7 (design review, pre-existing): the Beschrijven pane at 1440 ("Foto" reads as a heading with nothing under it,
  the "Wat heb je gegeten?" label indented 16 px from its textarea, the segmented control and textarea 1120 px wide);
  more visible now that Beschrijven is the default (ADR 0022 F33.6).
- Nit 8 (design review): on Vandaag the note's feel question (ADR 0027 N6) and the "Even checken" body-spot card both
  ask to answer in the coach; judge with the 14-day feel count (batch9.md Q6), not ruled now (ADR 0022 F33.6).
- The breadcrumb "Eten ·" wraps at 320 px (web).
- `CoachActionService` writes its logger's type fully qualified (a nit from the coach review).
- ADR 0025 A24.8 not done: `CoachActionService`'s `NotificationService` parameter is still nullable (no live bug: the
  only production construction passes it).
- The app's FEEL card evidence is a commonTest decode of the `coach-feel` fixture only (A24.6); no app UI test.
- Not run: the simulator walks of `usage-eten` / `usage-eten-done` and the VoiceOver checks of the editor focus
  (ADR 0022 F33.1) on the app.

## Now (state for fresh teammates, 2026-11-30)
The app is primary; the web follows its IA later (the user asked to focus on the app first). All work is on `main` and pushed
(standing permission to push main; pipelines publish the server images). Landed 2026-11-30: food log + adaptive
target (ADR 0022) incl. fixed meals (F15) and the barcode flow; the redesign with the Coach tab as the heart (ADR 0024
§4.2) and the compact check-in done through the coach (§4.3, A10 incl. body spots and old spots); the coach as hub
(ADR 0025: read tools, action cards FOOD_LOG/PROFILE/FIXED_MEAL/CHECKIN/BODY_SPOT, links); consults + workout builder
(ADR 0026); lighter Gemini models + backup model + short thinking + thought signatures (ADR 0021 R37–R40); phone
calendars (ADR 0023) and Dagboek as Verloop's third segment (§4.4); the coach knows the time of day (A10.7); CI split
into parallel jobs (~12 min); local stack as launchd login services (`tools/run-local.sh install`).

**Done the evening of 2026-11-30 (on main, pushed):** sport in the calendar (ADR 0023 §9: recognised on the phone,
only the kind leaves it); the daily coach note on Vandaag (ADR 0027, app + web); the remaining coach action kinds
JOURNAL, WORKOUT_STATUS, FOOD_EDIT, FOOD_DELETE, WEEK_DRAFT (ADR 0025 A11–A13); the settings parity audit (every web
setting is editable in the app; stale "add the key in the web app" words removed; the web got the admin Mealie default);
web round 1 (ADR 0028: nav Vandaag · Coach · Eten · Week · Verloop, one segmented control per Verloop page, the note).

**Also done 2026-11-30 (late):** web rounds 2 and 3 (ADR 0028 items 7–14: global actions, /gewicht, settings
regrouped, one chip style, Klaar only from the check-in, capsule buttons in three roles, D23 segmented everywhere, no
⌘1–5 on the web by decision); the new app build is installed on the user's iPhone.

**Done 2026-12-01 (on main, pushed):** web round 4 (ADR 0028 items 15–19: FormField fields, Week without the weight
foot and coach link, no mid-word splits, /gewicht confirms, spot fixture, D6 line in screenshot.mjs); one selection
grammar on both platforms (D72; app switches follow it); the app's connect screen (short timeout, Unreachable with
Opnieuw proberen / Ander adres, the stones mark, auth-off servers go straight in); `run-local.sh` also allows the Mac's
`<name>.local`; the daily note follows the conversation (ADR 0027 N3); the coach acts the way it talks (ADR 0025
A14–A18: two-tier claim guard, food cards with macros, fixed meals, opinions, card replacement, and one-day changes
without a plan via `plan_override` V32 with occurrence items in Week/Vandaag on web and app).

**Also done 2026-12-01:** occurrence items matched to activities and the no-plan verdict (ADR 0025 A19); food from a
photo in Eten › Beschrijven and the Coach (ADR 0029 incl. P1/P2: dish or packaged product, OFF lookup, photos never
stored); the app with all of it is on the user's iPhone.

**Also done 2026-12-01 (evening):** natural portions (ADR 0030 incl. PO1/PO2: "4 plakjes" with − / + steppers on
estimate rows, grams per portion remembered per food in `food_portion_memory` V33, never the whole pack by default,
the coach asks in portions); a visible "Foto voorbereiden…" step while a photo is read (app and web); the Eten ›
Toevoegen sheet at AX5 (no overlap with Klaar); the flaky backend calendar test (TOO_LARGE vs UNREACHABLE) and the
flaky TodayNote UI test fixed.

**Done 2026-12-02:** the data moved from the Mac to the owner's server (ADR 0017 D1, `deploy/README.md`; the server's old
database is kept as a dump next to the server compose); Body Battery null cells (D11); beer and wine
estimates kept with unknown macros (ADR 0022 F16); a persona user test (seven personas, a product owner's triage in
`docs/user-tests/2026-12-02-persona-test-decisions.md`) and its eight fixes on app and web (ADR 0020 W19, 0021 R41,
0022 F17 incl. the review rulings F17.6, 0025 A20): honest privacy and consent words, no medical advice plus a doctor
line, dropped estimate items named with "zelf invullen", weight from Garmin Connect explained, unsent food input kept
in memory, a one-tap "Foto" on Eten, Verloop at large text, plain words ("verbrandt", "take it easier"). UI test JVMs no
longer show in the Dock.

**Also done 2026-12-02:** the coach names the day in words and never prepares food or journal items already logged
(ADR 0025 A21); food search puts known calories first, collapses the unknown ones and offers "Laat de coach schatten"
(ADR 0022 F18, backlog B3). Macros per meal and named unknown macros (ADR 0022 F19, design D74, backlog B4); the
Zoeken redraw bug (a pick before the day loaded did not redraw); a long list-row value no longer squeezes its label into a
letter column ("Je dagdoel", a regression of the UX8 words). "Ook vandaag" copies yesterday's meal in one tap with
undo, and "Eerder toegevoegd" rows get a one-tap "+" (ADR 0022 F20, design D75, backlog B1; `POST
/api/food/days/{date}/copy`). Polish round 1: the AX5 entry row no longer clips its value; Settings › Coach pages that
failed to load offer "Opnieuw" (backlog B18); the fixture server maps a date path segment to `D`, serves `?date=` from
`.date=<offset>` files and has a `food-same` scenario (the copy rows on the web). A fixed meal is logged item by item
and the coach gives one item per food with macros (ADR 0022 F21). A carb target and fuelling around long sessions,
opt-in (ADR 0022 F22, proposal `docs/proposals/b5-carb-target.md`, design D76, backlog B5): with the guide off the kcal
target is unchanged; fixed sessions now count in the training add without an accepted plan; a session marked done by
hand and its own activity count once; fixed run/ride/swim/walk sessions up to 300 min. The weight direction
LOSE/HOLD/GAIN with safe gain caps and a neutral 7-day line after an over-target day (ADR 0022 F23, design D77,
backlog B7): existing users keep their exact target (V35), new users start "not chosen", both clients read an older
server's deficit as LOSE.
Vandaag by goal (ADR 0024 §4.5, design D78, backlog B6): for LOSE/GAIN the Eten and Gewicht rows with a goal line
("Nog 820 kcal · nog 90 g eiwit", "nog 4,5 kg tot 80,0 kg") come first, under the coach note; training, recovery and
sleep fold into one remembered disclosure ("Training, herstel en slaap"); open spots stay visible; the direction is
remembered so the order does not jump while the profile loads.
Push notifications v1 (ADR 0031, PO doc `docs/user-tests/2026-12-02-notifications-decisions.md`, design D79): Web
Push for the web, the PWA and the iPhone home-screen web app (iOS 16.4+), five types (T1 Training binnengekomen with
a "Hoe ging het?" feel, T2 Weegmoment, T3 Even checken, T4 Garmin-koppeling, T5 Je week), quiet hours, a daily cap,
pauses, per-type and per-device settings on web and app; a pure planner on run end and a 5-minute tick, a ledger, JDK
only RFC 8291/8292 crypto with a VAPID key the server makes itself (no server setup), lock-screen-safe payloads,
nothing about the type in clear (no Topic, one TTL, padded to one size), a push-service host allow-list. Two review
rounds (A3, A4).
Open from push v1: the native app cannot receive pushes (free Apple team; APNs needs the paid program); "Zet op
beginscherm" and the NL iOS 26 words not checked on a device; the service worker is unit-tested only, not in a real
browser; at AX5 "binnengekomen"/"Trainingscijfers" break inside the word (joins AX5 soft hyphens); the coach does
not read the feel yet; the due-spot row under the feel block; a faster activity poll for T1 (rate budget). Native
APNs: later (owner 2026-12-02).
Weekly weigh-ins count (ADR 0022 F24; the owner asked that weekly weigh-ins, and more a week when the weight gives
no grip, really count): the weight change in the adaptive target comes from a Theil-Sen trend line through the
weigh-ins of 28 days with a grip OK/SPARSE/NOISY (OK needs ≥ 4 weigh-ins and ≤ 350 kcal/day uncertainty); only OK
learns, a learned target is kept at most 28 days without grip ("Geleerd uit eerdere weken"); the weight screen's change
per week uses the same line; "Zo leert het" names the grip; T2 asks for extra weigh-ins (additive, ≤ 3 a week, never on
consecutive days) when the weight shows real scatter (ADR 0031 A5). Two review rounds (F24.8, F24.9).

Weigh days in the week plan (owner 2026-12-02: weighing belongs in the week plan;
ADR 0022 F25, ADR 0031 A6-A8, design D80): `weighDays` in the profile (picker in "Wat de coach van je weet", doors on
Gewicht and Meldingen), "Wegen · 's ochtends" / "Wegen · ✓ gewogen" in Week (no weight value, no miss state), T2 in
plan mode (a morning window, a Garmin weigh-in refresh right before sending, never moved to the next day, a
process-wide pause after a rate limit); the single `weighDay` retired (V37 moves it into the plan).
Open: D80 R-3 (the fixed-meal Dagen picker adopts the weigh-day grid); the stub stack has no weigh-day seed; no
simulator or device check of the new app screens.

**Next:** from the persona test backlog, in the product owner's order: B8 own products per 100 g; the rest is in the
decisions doc section 4; push v1.1 candidates in the PO doc §5 (food-not-logged opt-in, strength PR highlight). B2 (a
weight entry in
GarminCoach) is closed (owner, 2026-12-02): weigh-ins from a scale come through Garmin, and one
set by hand in Garmin (`USER_SETTING`) came through as well, so ADR 0021 #5 "weighed in Garmin"
stands and the `weight.source` footnote is enough.
Open from B7: the iOS UI test `TodayRedesignUITests` was updated for the new door words but not run on a simulator;
the app cannot hide "Aankomen" against an older server (the web does). The diabetes lock stays without a structured
health field (owner, backlog Q2: no field). Done in backlog batch 1 (D81, main 21935546, 2026-12-03): the garmin-stub
long-day scenario and weigh-day seed, Compose focus tests for undo and "+", "Opnieuw" on every settings page, AX5
soft hyphens at render (app), the invisible-character lint, the shared Dagen picker, B17 save-on-tap spot flow with one
new-spot entry, B21 words; review fixes: "Opnieuw" resends the failed answer. Done in backlog batch 3 (2026-12-03): the coach reads
each workout's feel label, never the note (ADR 0021 R42); the due spot row under the feel block (D82); the activity
poll every 20 min in daytime so T1 lands within ~20 min (ADR 0001 A1, ADR 0031 A9); the env-gated one-voice count
(ADR 0021 R43, V39; the owner's 14-day run is U8). Done in backlog batch 4 (2026-12-03): the unsent describe text
survives a process kill, text only (ADR 0022 F26, ADR 0029 P3); alcohol as its own nutrient (F27, V40); own products
per 100 g/ml and the fixed-meal editor's items (F28, V41, ADR 0030 PO3). Done in backlog batch 5
(2026-12-03): B23 (the BEHIND lead under a normal call names the far-off metric, "Vooral door" opens Herstel at it;
ADR 0014 S8c/S9a, D83), B10+B20 (sport lines per week on Verloop, pace in Trainingen; S16c, D84), B11 ("Verplaats
naar…" through a USER card; ADR 0021 R44, V42, D85), B19 (pins and geschat max; ADR 0015 K14-K19, V43, D86). The
open items of batch 5 were closed in backlog batch 8 (2026-12-05, brief `docs/design/v4/batch8.md`): a mark stays on
the line of its word on web and app (D89); Zoeken's methods and search hint and the Trainingen rows fit narrow web
(D91, the app's hint too); the HARD-day guard has two tests that fail without it (ADR 0021 R45); the caution on a
check-in morning stays below "Even checken" by owner decision (ADR 0024 §4.6, measured). Open from batch 8: the "›"
(`GcButtons.kt:97-107`) and "↗" (`GarminPages.kt:163`) still use inline placeholders and can break from their word at
AX5 (same Skia cause as D89); at AX5 a mark that starts a line sits ~5 pt in from the text edge (optical inset, as the
old placeholder); the app's search hint at AX5 reads only "Zoek e…" (a shorter `food.search.placeholder` is an owner
question, ADR 0022 §10); web Vandaag at a 200 px viewport overflows by 52 px (`a.v3-score`, the fit links;
pre-existing); the B23 easy/rhr JVM snapshots differ between runs (goal-order timing), so a design diff on them is noise;
the app's search-hint ellipsis has snapshot evidence only (no semantics seam).
Open from the batch: a real-device check of the Foto button (the 450 ms picker delay on iOS, the web's
programmatic file input on a phone browser); `GcTextField` help now also sits in `stateDescription`, check VoiceOver does
not read it twice.

**Next:**
1. Real run on the user's iPhone: a dish and a jar by photo (ADR 0029), then a pack of kalkoenfilet adjusted to
   "4 plakjes" (ADR 0030); the next time the same food is offered as 1 plakje with the remembered grams.
2. The owner's server: confirm the reverse proxy allows ≥ 5 MB bodies on `/api` (NPM `client_max_body_size 5m;`, see
   `deploy/README.md`) before the photo build is deployed there.
3. App: Skia does not hyphenate (`Hyphens.Auto` has no effect), so long Dutch words such as "Ovengebakken" still break
   mid-word at AX5; consider soft hyphens in the words or a smaller step at AX5.
4. App: the daily note's Loader can fold a same-text reload into the state on show when its short refreshing step is
   never composed (seen in `TodayNoteUiTest`, now made deterministic with a changed text); harmless for users, but a
   counter-based fix in `Loader` must keep "a note that arrived while scrolled waits for the next load".
5. Lint: a check against a raw U+00A0 in Kotlin sources (write ` ` by code, as PO2 does).
6. Later: watch app (Connect IQ; needs the user's Garmin developer account), quality waves 2 (structure) and 3
   (tests), a real Gemini run of the consult flow and of the daily note, shard the `scenarios-app` CI job if it stays
   the longest.

**Open / deferred from 2026-11-30:**
- app: the three ⌘-chord UI tests only pass one per fresh simulator boot on a headless simulator
  (`mobile/iosApp/scripts/run-chord-tests.sh`); a plain run of the whole UI target is red on such a Mac.
- app: the per-user calendar key uses the username (a renamed account starts OFF); EventKit bridge only
  compile-checked, the first real run is on the user's iPhone.
- backend CI: the Kotlin compiler failed twice on CI (internal error, then OutOfMemory); memory is now set in
  `backend/gradle.properties`. If it recurs: `kotlin.incremental=false` or no build cache for compile on CI.
- elevator-pitch video: parked by the user.

## Earlier (2026-11-29)
- **Week planner + coach, slice 1 (ADR 0021, spec `agent-os/specs/2026-11-29-1032-week-planner-coach/`)**: on main
  (5cd1f5cc, not pushed). A language model plans, deterministic guardrails G1–G9/M1–M2 guard (one `ProposalValidator`
  at create and accept, R26/R27); FALLBACK plan without a model or consent; Sunday 18:00 drafts; adjust proposals
  T1–T4 + CHAT; coach chat with intake and tools; weight from Garmin (kg per spec, R1); ICS feeds (busy only); Mealie
  meal plans written on accept; each user's OWN model key (R16: the owner does not pay for anyone else's use), provider-neutral
  port (OpenAI-compatible adapter = Gemini or local Ollama; Claude adapter later); secrets and first-time setup in the
  UI (R15). Web + app (Week tab replaces Wat werkt, D33). Rulings R1–R29, design D33–D51. Retro 022.
  **Open until the user is home (ADR §13 real-data check, counts only, with consent):** Mealie version, `entryType`
  values and recipes with numeric calories; one real ICS feed; first real weight sync (unit kg plausible); one real
  draft with the user's Gemini key (latency, violations repaired/downgraded). Also not run: `docker compose --profile app`
  smoke with a real key (stub stack smoke passed: draft MODEL via fake, 4 meals into stub Mealie, chat turn).
  **Next (user):** slice 2, food log + daily target (MyFitnessPal replacement): ate-my-planned-meal, Open Food Facts
  search + barcode, LLM describe-estimate, kcal + protein target from weight trend. Not shaped yet.
  **Deferred should-fixes:**
  - app: native date picker for Wanneer (UIKit interop; today an ASCII text field), fixed-session Toevoegen as the
    toolbar `.confirmationAction`, steppers lack the adjustable trait, inline GENERATING spinner, feed status stacking
    below 400 pt, setup row spoken "niet klaar", repeated "coach staat uit" notice; iPad 11" portrait top tab bar hides
    Dagboek behind a scroll chevron (D33 "5 tabs visible" fails there: needs an iPad layout decision); per-reason
    secrets words need the user's role in the app session.
  - backend: `JdbcChatTurnStore` has no forced-rollback test; a chat `update_profile` patch is validated on the turn's
    snapshot only (earliest ≥ latestEnd possible when the user edits concurrently); daily chat limit is count-then-
    insert; DNS resolution is outside the 15 s outbound deadline (R25.8); proposals keep a fallback refusal when the item
    already has an unrelated violation (R26.4).
  - web: `week.collapse` unused; the 3440 dock leaves ~1400 px empty (no user request); W8 uses a viewport breakpoint.
  - tools (retro 022 P11/X3, the architect's FIRST task of the next deliverable, before any client brief):
    `tools/fixture-server.mjs` (ADR §9 fixtures per scenario, echoes PUT/POST, `/__set?scenario=&now=` pins the clock;
    for `next start` and the simulator; fix mobile/README.md:114 which names a missing `fixture_server.py`),
    `tools/screenshot.mjs --eval/--measure`, `tools/words.mjs` (writes both clients' dictionaries from ADR §10).
  - test: `ProposalValidatorTest.assertSound` uses `Guardrails.check` as its own oracle; add an independent
    overlap/past/minutes oracle and generated weeks that already violate rules (test-levels.md "Safety invariants").
  - app settings forms (R32, 2026-11-29), deferred should-fixes: bar titles "Gebruiker toevoegen" and the
    first-login title still truncate at 0.8 (0.7 or move the first-login title into the content); "Verloopdatum"
    label breaks mid-word at accessibility sizes (picker under the label there); Koppelingen "Opnieuw" after a load
    error doesn't re-read `/api/admin/setup` (Mealie address row shows "—"); word gap `setup.notDone` ("niet klaar")
    for spoken setup rows; VoiceOver focus on the changed row after a save (R33); iPad row-anchored confirmation
    popovers (item named in the title instead).
  - model picker (R34/R35/D66), deferred web polish: list-call INVALID_FORMAT should follow the app's reading
    (`model.keyRequired` only when a stored key was left out; a malformed typed key → generic key error, R36 below);
    the disabled key-first box still draws a chevron (D66: none); loading shows no spinner; `const presetOf =(`
    formatting; Swift ModelPickerPage hard-codes bg/surface hex (can drift from the Kotlin tokens).
  - Flaky (classified, test harness race): `mobile/shared` `AuthTest` "a wrong initial password keeps the first login
    form…" — MockEngine appends to a plain list while `awaitReal` iterates it on another dispatcher
    (ConcurrentModificationException). Fix: synchronized/copy-on-write list or a counter.
  - Possibly flaky: `mobile/ui` `WeekRouteTest` "Presteren door … iPad width" (ComposeTimeoutException once in a full
    build under load; passed 4x since).
  - Possibly flaky, still to classify per verification.md before the next first brief:
    `frontend/tests/coach/SpotHelp.test.tsx` ("several held weights still make one row"), insights components test.
  - leftovers: an A3 implementer wrote logs/`*.orig` into another session's scratchpad (a `/private/tmp/`
    scratch folder); harmless, delete when convenient.

## Earlier (2026-11-24)
- **Next level: ADR 0019, multi-user data** (accepted 2026-11-24, incl. the Garmin Personal API terms risk in its
  section 0). `user_id` + RLS on the 28 data tables, key/sync/zone per user, admin user management. Rewrite the rules
  in its section 9 (`agent-os/standards/database/migrations.md`, `global/secrets.md`) as part of that level; the
  `CLAUDE.md` "Never" line is already rewritten. A new key path (per-user key dir) is added to the test guard, and `TestIsolationTest`
  asserts it resolves under `build/`. `TodayView.test.tsx` flake fixed (0bd40a8: assertion raced a passive-effect fetch); `frontend/tests/coach/SpotHelp.test.tsx`
  ("several held weights still make one row") may have the same race: check it. Gap review and rulings U1-U14 in the ADR;
  per-user time zone (section 5) deferred by the user (U7).
  ADR 0020 (fitter or careful) adds no tables; its reads (status, strength advice state with `HOLD_WEEK:` ids) go
  per user with the rest.
- Fitter or careful (2026-11-24, ADR 0020, spec `agent-os/specs/2026-11-24-0812-fitter-or-careful/`): weekly verdict
  FITTER / STABLE / WATCH / null on the last full ISO week (changes Monday) plus a midweek early WATCH; six evidence rows
  (VO2 max 12 w, fitness age as context until 12 weeks of snapshots, resting HR and HRV 4 w vs 4 w, ADR 0004 load ratio
  incl. strength, recovered mornings). WATCH = ≥ 2 caution rows incl. a body row (W15, user, after the real-data check:
  27 weeks, 19 judgeable → FITTER 2 / STABLE 11 / WATCH 6). Effective WATCH caps today's call at NORMAL (WEEK_CAREFUL),
  settled FITTER supports (WEEK_FITTER), and turns strength increases into HOLD (`HOLD_WEEK:` ids, W13). Served on
  `/api/status` (`performing.week`, `weeks[].fitness`); web `/presteren/week`, app pushed screen, Today row under
  Presteren, Verloop words. Words frozen in ADR §7 with parity tests in both clients (X2). Real-data harness:
  `StatusDistributionCheck` week section (env-gated, counts only). Stub scenarios `fitter`, `watch`, `early-watch`
  (fixtures pinned for Sunday 2026-11-29, W12: the default stub's verdict depends on the weekday).
  Deferred: fitness-age history backfill (unverified API assumption, W2); web because-line after a session shows the
  session, not the WEEK_CAREFUL mover (pre-existing AFTER_SESSION form); iPad ledger lacks the Herstel extra row
  (`wideExtra` null); "In Verloop" door subtitle differs web/app; Verloop row spoken order (app: week word last per D29,
  web DOM order puts it after the range); the "+ in je voordeel" key shows when no row has a mark (LEARNING/NO_DATA);
  `fitness` package depends on `call` for the 1.3 constant; fitness-age card `change12w` keeps the pre-W14 rule; app
  dark mode / AX sizes and iPad 13" portrait not shot; agent-device taps land ~60 pt low in iPad landscape (tool).
  After the merge with login (simulator smoke behind auth, all pass): the app's Presteren door sits with the other doors
  at the bottom, not as a lead door (§8 wording); Trainingen card says "2 voorstellen open" when both are week holds;
  the stub compose has no auth switch (the smoke used an override file with GARMINCOACH_AUTH_* on backend-stub).
  Possibly flaky: `frontend/tests/coach/SpotHelp.test.tsx` "several held weights still make one row" (1 fail, passed on
  rerun). Retro 020.
- Login and public access (2026-11-24, ADR 0018, branch `t3/api-login`): users table with a bootstrap admin from
  `backend.env`, opaque sessions (WEB cookie, APP bearer in the iOS Keychain, per server URL), throttle per IP (R13:
  rightmost X-Forwarded-For) and per username, `/login` + Settings Account on the web, login/checking screens in the
  app, frontend image + `deploy/compose.yml` for Nginx Proxy Manager (`deploy/README.md`). Test JVMs can no longer
  reach the real Garmin API (`backend/gradle/test-hosts`, `TestIsolationTest`): an early test run before that guard
  likely made one real token exchange with the user's key. Rulings R2-R14 in the ADR. Deferred:
  - web: inline confirm for "Overal uitloggen" (v4 D12; mild, you can log in again); show-password toggle; close the
    password form after success; focus the password field after a failed login;
  - web, pre-existing: the Synchronisatie panel's long key-file path overflows its panel at 390 px;
  - app: "Account beheren" row linking to the web settings (only if wanted); device check that the iOS save-password
    prompt appears (autofill content types);
  - backend: concurrent bootstrap on an empty table can fail one instance once with DuplicateKeyException (restart
    fixes it; single instance is the deployment model);
  - tools: `tools/screenshot.mjs` cannot log in or fake responses; the designer wrote a CDP driver in a scratchpad
    (scenario/`--script` support would make auth states reproducible).
- Pain-aware coach (2026-11-23, ADR 0016, spec `agent-os/specs/2026-11-23-1621-pain-aware-coach/`): curated library
  (131 exercises from free-exercise-db @f00c92c, Dutch steps, gentle flags, avoidParts, Garmin keys; `tools/library/`),
  suggestions per open spot (STRETCH/GENTLE/REST, physio line, recurring → strength), stricter mode on shared muscles,
  HOLD in the strength coach, Done = STRETCHING journal entry (V11). Web + app; shots `docs/design/v4/coach-shots/`;
  stub: `tools/stub/coach-seed.sql`. Real-data check on a copy: 3 spots, plausible picks; back extension and split squat
  held while the lower back hurts. Deferred: curated equipment notes (strap/wall/chair ids in ADR P11); recurring
  threshold calibration after ~6 weeks of body-log data; photo provenance unstated upstream (bundled, personal use);
  push/pull and left/right balance; library browser; spot page uses ~¼ of 3440; spot question still has Opslaan (D2);
  app 'Voor je lichaam' header lacks the web's note; no cross-client word-parity test; tab-bar bottom inset on long
  pushed screens not measured; concurrent first STRETCHING creation race (narrow).
  Possibly flaky (record, classify next time per verification.md): `frontend/tests/status/TodayView.test.tsx` 1 fail in a
  full run (ADR 0016 web round 1, passed in isolation); one unnamed web test 1/5 under load ~18 (name lost to a pipe).
  Applied after user approval: SubagentStop matcher (mobile-implementer, ui-ux-designer in; explorer/Explore out) and
  X3 (device tools for the designer). X1: start the next deliverable in a NEW session.
- Strength coach (2026-11-23, branch `t3/workout-planner-auto-weights`, ADR 0015, spec
  `agent-os/specs/2026-11-23-1422-strength-progression-coach/`): the Personal API cannot change watch workouts, so
  GarminCoach advises instead. Per-set data and the Garmin workout that was run are decoded from stored FIT files
  (V10, `StrengthBackfill`; no new Garmin endpoint); advice UPDATE_WORKOUT / ADD_WEIGHT with Done/Dismiss; Kracht page
  under Trainingen + Vandaag line, web + app; glossary "Kracht" in `docs/design/glossary-nl.md`; shots in
  `docs/design/v4/strength-shots/`. Real-data check on a DB copy: 28 sessions decoded, 6 plausible advices after K13.
  Deferred: recovery-aware hold/deload, plateau and planned-heavier advice; "since <date>" note when sessions fill
  only part of the range; y start label on the top-weight chart; iPad two-column exercise page; "Aangepast" vs
  "Gedaan" wording on UPDATE_WORKOUT; app sheet scrim alpha (§2.4); `activities()` loads all sessions per request
  (fine at ~30); non-strength FIT files with workout steps (runs) store category-less steps; CARDIO shows as an
  exercise; no undo UI (K9); simulator click-through of the new routes not done (compile + JVM snapshots only). Retro 017
  applied. Next (user, 2026-11-23): pain-aware coach with an exercise + stretch library (free-exercise-db, public
  domain, 876 exercises / 123 stretches; image provenance unstated), linked to Garmin exercise names. Not shaped yet.
- Level 12 (2026-11-23): design v4 "Steen en inkt" (`docs/design/v4/system.md` + `decisions.md` D1–D26, binding for
  app + web; four designer proposals and debates in `docs/design/v4/`). Web: always-open check-in (tap = saved),
  ledger, detail pages, settings. App: native SwiftUI shell (TabView `.sidebarAdaptable`, NavigationStack per tab,
  Compose screens; ADR 0012 amendment, spike GO), AppHost keeps stores outside Compose, AccentColor = ink; fold on
  393 × 852 measured at the glass bar (788 pt, "Korte nacht" ends at 728). Retro 016. Deferred: AX3/AX5, Increase
  Contrast and grayscale shots (app); custom cairn SF Symbol (tab uses `mountain.2`); VoiceOver order across shell and
  Compose not re-checked on device; iPad Compose hover; scrub only on Herstel cards (not sleep/load); Presteren 3 m/1 j
  show 28 days (`/api/status` only); "Slaap & stress" truncates in the iPhone segmented switcher; iPad day-rail draws a
  grey block next to "meestal weg"; key remove/replace in the app opens web Settings (ADR 0002); Dagboek double
  segmented controls; mock backend lacks stored PUTs and `/api/insights`; agent click-through via Xcode MCP
  DeviceInteraction not achieved ("Session not found" / permission denied; XCUITests used instead); still open from
  Level 11: `awaitTurn` clock-backwards, catalogue body-part labels.
- Level 11 (2026-11-23): "how am I doing?" central. Design v3 (`docs/design/v3/system.md`, binding for app + web;
  research, audit, 3 concepts, critique in `docs/design/v3/`), ADR 0014 (accepted; `GET /api/status`,
  `GET /api/healing/{part}`, V9 `sleep.first_synced_at`, stub scenarios T1–T8, S28 real-data check passed with one
  accepted flag), Today = verdict + Presteren · Herstel · Slaap & stress, Dagen → Verloop, Alle cijfers, healing page,
  cairn mark/icon. Retro 015. Deferred: Trainingen / Wat werkt / Dagboek root ledes not yet in v3 shape (web + app);
  readiness slot bar still read from `/api/dashboard` (status has no factors); fixtures for a PERFORMING-led verdict and
  healing IMPROVING / SLOWER_THAN_USUAL / WORSE (core-tested only); `docker-compose.yml` doesn't pass
  `GARMINCOACH_STATUS_PHASEOVERRIDE` and its STUB_SCENARIO comment lists only default / rest-paid-off; Cijfers range
  control (app); grayscale/states sheet (web); `GarminPersonalApiClient.awaitTurn` sleeps the full difference when the
  clock goes backwards (seen in a test; possible after an NTP correction); body-part labels come from the catalogue
  ("Rechter bovenste kuit") where the mock says "Rechterkuit".
- Level 10 (2026-11-23): the web app adopts design v2 "Instrument" (spec `agent-os/specs/2026-11-23-0900-web-design-v2/`,
  shots `docs/design/v2/web-shots/`, retro 014); v1 `docs/design/system.md` is superseded. D7 (null stress durations)
  registered and fixed. A readout Garmin has not delivered yet says "nog niet binnen" (web + app).
  Deferred (web vs system.md): effect-strip session dots and the with/without strip plot (contract sends aggregates
  only), Wat werkt filter chips, slope plot "Toon als tabel", HR zone 4–5 shading, Today metingen settings,
  TrendSquares component, icon rail + list pane on Dagen/Trainingen, sync line in the sidebar; keyboard order differs
  from visual order below 1100 px (CSS `order`); `agent-os/standards/frontend/ui-states.md` still cites v1;
  possibly flaky `tests/insights/components.test.tsx > opens the finding a #hash points at` (1 fail in 3 runs).
- `main` is green: Levels 1–9. Level 9 = iPhone/iPad app in `mobile/` (KMP + Compose Multiplatform, ADR 0012),
  design v2 "Instrument" (`docs/design/v2/system.md`, binding for the app), `/api/history` (ADR 0013); retro 013.
- Level 8: Level 8 = Dutch (default) + English (`frontend/lib/i18n`), ADR 0011 (band rows
  against your 28-day normal, trends in words, rest paid off, warming-up, sleep feedback), inspiration research in
  `docs/design/inspiration.md` (deferred ideas 2, 3, 4, 7, 11, 12, 14; Day height ~1,931 px at 390 to trim; retro 012).
- Earlier: Levels 1–7. Level 6 = phone-first redesign (`docs/design/system.md`, binding). Level 7 = the
  journal (ADR 0010, rulings J1-J14): 13 items logged for today/yesterday (optional body parts), WITH/WITHOUT effect
  cards on What works, journal items as previous-day events in the pain patterns, and one-tap "moments" from Garmin's
  own Body Battery RECOVERY/NAP/STRESS events with intraday-HR context. V8 (`journal_entry`, `journal_moment`,
  `body_battery_event` backfilled from `body_battery.raw`) applies to the real DB when main restarts the user's backend.
- No lead worktrees or branches should be left; the stub stack may be running (seeds: README, `tools/stub/`).
- Code optimisation pass (2026-11-22, merges d07be2f/639d612): batched `dashboards(dates)` (youVsGarmin ~70 -> 5
  queries, workout detail memoised), shared EffectStats, core testFixtures for fakes; frontend shared request/error/
  format helpers, `useKeyedRead`, dead code and CSS removed. No contract change. Not done: FakeBodyLogRepository/
  FakeWorkoutQueries dedup (app copies behave differently), DashboardController's extra dashboard(requested).
- Level 7 deferred: What works over the phone budget (accepted exception, `system.md`); moment title wraps at 360.
- ADR 0005 phase 2 (time-of-day comparison) is PARKED; snapshots keep collecting (roadmap "Later" 4).
- Rulings live in ADRs (`§ Rulings`) and `docs/design/system.md`, not in messages.
- Usage: run `python3 -I tools/usage-report.py <session-dir> --since <level start>` per retro; targets in the latest
  retro (`docs/retros/013-level-9-mobile-and-design-v2.md`).

Levels 1 (sync), 2 (dashboard, ADR 0004), 3 (workout response view, ADR 0007), 4 (what works for you, ADR 0008)
5 (experience home, ADR 0009), 6 (UI/UX overhaul) and 7 (journal, ADR 0010) are done. The levels below follow
`agent-os/product/roadmap.md`. Before you build one, shape it with `/shape-spec` into `agent-os/specs/`.

## Level 2: Daily stats dashboard (Roadmap 1.2): DONE
Built as ADR 0004: personal baselines (7-day and 28-day), the GarminCoach readiness score (5 weighted factors, with
the contribution of each shown), Body Battery at wake, load ratio, `GET /api/dashboard`, and the dashboard at `/`
(settings moved to `/settings`). Integration was verified against a copy of the real data: 203 days, 0 contract
problems. Retro: `docs/retros/005-level-2-dashboard.md`.

Deferred from the Level 2 final review (with reasons):
- **V4 backfill ignores the Body Battery descriptor list** (it always uses element 0 for the timestamp and 1 for the
  level). The live mapping honours descriptors. Real data has no descriptors today, so the two agree. Revisit if
  Garmin starts sending descriptors: add a V-next re-backfill from `raw`.
- **Logs (not persisted text) may still carry full exception messages for non-JDBC, non-Garmin exceptions.**
  Persisted and returned text is clean by type, and JDBC messages are values-free (`logServerErrorDetail=false`).
  Watch item, not a known leak.
- **Tie-break when one Body Battery sample appears under two `calendar_date`s:** deterministic (calendar_date order)
  but not documented in R9. Low impact.
- **Design (direction A), deferred §1.5.3:** direct labels under stacked-bar segments (sleep stages, stress levels).
  The build uses an ordered swatch legend instead, because narrow segments (e.g. Awake 0:04) need width-aware label
  placement. Should-fix for a later design pass.
- **A tab left open past midnight** keeps the previous day as "today" (so-far labels, Next/Today) until Today is
  clicked or the page reloads. `serverToday` is learned once per mount, and browser and server zones may differ.
  Documented in a code comment.
- **Time-of-day comparison (ADR 0005), phase 2:** the user chose (a) plus b'. Phase 1 (collect `daily_progress`
  snapshots hourly) is being built. **Trigger for phase 2:** at least 7 distinct past days in `daily_progress`
  (`SELECT count(DISTINCT calendar_date) FROM daily_progress WHERE calendar_date < current_date`). Then amend ADR 0005
  with the contract (`asOf`, `baselineSameTime`), and both leads build it contract-first.
- **Deep link `?date=` before the server's "today" is known:** the browser's local date is used for the Next button.
  A 400 is handled by the error card. Cosmetic.

## Level 3: Workout response view (Roadmap 1.3): DONE
ADR 0007 (rulings W1-W10, W8a), spec `agent-os/specs/2026-11-19-1600-workout-response-view/`, retro 007.
Deferred should-fixes (no contract change):
- Backend e2e (`WorkoutEndToEndTest`): readiness values and `before.readiness.status` only weakly asserted; 4 of 6
  morning Metrics not key-checked; non-null drops and > 300-sample downsampling covered by core tests only.
- `earlierOfType` (comparison) drops a same-start sibling of the same type; not fixed (multisport legs differ in type).
- Each detail request makes up to 13 unbatched dashboard computations (ADR 0007 Consequences).
- Frontend: type filter not kept in the URL; loading state not at final size; error-state left rule; week grouping
  and the empty margin beside the list at 3440; unified duration formats; HR axis end vs session duration.
- Stub has no workout with BOTH mornings `NOT_YET`; that state is covered by unit tests only.
- Designer's proposed standard entries (chart labels as HTML, aligned rows in side-by-side panels, aligned stat
  columns, ordered ramp for ordered bars): for the next design-standards pass.

## Level 4: "What works for you" + morning check-in (roadmap "Next"): DONE
ADR 0008 (rulings I1-I15), spec `agent-os/specs/2026-11-20-1300-what-works-for-you/`, retro 008. Effect cards
(per type, recovery, time of day, back-to-back; z vs. the 28-day SD, minimum 5, overlap excluded with a count) on
`/insights` and as a top-3 strip on today's dashboard; morning check-in (V6) with you vs. Garmin (14 days).
Closed from retro 007: both mornings `NOT_YET` on screen (stub S6 walk).
Deferred should-fixes (no contract change):
- Backend: `youVsGarmin` makes 14 `dashboard()` calls per request (25 ms on the stub; batch only if slow on real data).
  I11 test should also assert the headline metric; the 12:00 fallback is tested for a null `sleep_end`, not an absent
  day row. Check-in: broad `RuntimeException` catch, no body size cap (localhost + Origin filter), duplicated
  `FakeCheckinRepository`. Stub: S2/S3 asserted at a fixed TODAY only, loose "Monday normal" assertion.
- Frontend: global `button:disabled { opacity: .55 }` (now an anti-pattern entry); `/insights` 1440 layout assumes
  "By session type" is the longest kind; past-date, saved and error states only tested, not screenshotted; the null
  `MetricEffect` branch is rendered only indirectly; check-in placement in `DailyDashboard` not tested.
- Tooling: `tools/screenshot.mjs` lists no culprit when text overflows a table cell (exit code is still right):
  walk text nodes when the list is empty (retro 008 P8, deferred).
- Agreement statistics for you vs. Garmin: after about 20 check-ins (shape decision).

## Level 5: the "experience" home: DONE
ADR 0009 (rulings B1-B19), spec `agent-os/specs/2026-11-20-1440-experience-home/`, retro 009. Body log (70-part
catalogue `docs/adr/0009-body-parts.json`, episodes computed on read), follow-ups, pain patterns, today's call
(readiness base lowered only by caps; verdict parity file `docs/adr/0009-verdict-cases.json`), last workout with a
route decoded from the stored FIT files (relative metres only in the API), Day details at `/day`.
Deferred (no contract change):
- Frontend/design nits: body-map key shown when nothing is marked; Level 3 "Time in zones" reads 100% zone 1 for a
  mostly below-zone-1 walk (copy question); INSUFFICIENT_DATA call could say what is missing (needs a contract
  field); designer's proposed anti-pattern entries (see retro 009).
- Product: group patterns by activity name as well as type (B4); last-workout card may skip short walks (decide on
  real data); mobility suggestions (roadmap Later 1).

## ADR 0019 follow-ups
All done in backlog batch 2 (ADR 0019 U19, 2026-12-02): the optional LOGIN role (server step: `deploy/README.md`
"Database login role for the app"), V38 drops the `user_id` defaults, the startup orphan key sweep, the U17 order,
`@NoOwnerScope` on 20 MockMvc classes and the cleanup/U18 wiring tests and fixes. The per-user time zone (U7) is
closed by the owner (backlog Q1 = a: the calendar day stays). Accepted residual: an injected `set_config` of the
user setting (U19.6).

## Known follow-ups from level 1
See the open issues in the level-1 report (risks section), mainly:
- Rate limits are unknown. Tune `min-request-interval` and the chunk sizes on the first real run.
- ~~Run once against the real API and compare actual payloads with the fixtures.~~ **Closed 2026-11-19:** live
  sync on 702efcb SUCCEEDED for 10/10 streams. Deviations D1-D6 are registered in `garmin/spec-deviations.md`, and
  `tools/garmin-shape-check.sh` shows only known items.
- Rate limits: no 429 was seen during the 180-day live backfill with the defaults. Keep the defaults until one appears.
- How far back activity history goes is undocumented. Check it with a real account.

## Deferred from level-1 review (round 2 nits)
- `ActivityEnricher` counts only *fetch* exceptions as attempts; an exception from `saveDetail`/`saveFile` (a row that
  can never be persisted) still fails the ACTIVITIES stream every run. Deferred: no realistic trigger today (decode
  happens in the fetch, samples upsert with ON CONFLICT). Revisit if a persistence error ever shows up in `last_error`.
- `failStaleRuns` is skipped (now logged at INFO) if a cron run starts between context refresh and ApplicationReady.
  Deferred: tiny window; the next restart cleans up.
- The renamed property `max-activity-file-attempts` -> `max-activity-enrichment-attempts` is only documented in the
  README, not via `@DeprecatedConfigurationProperty`. Deferred: no external users yet.
