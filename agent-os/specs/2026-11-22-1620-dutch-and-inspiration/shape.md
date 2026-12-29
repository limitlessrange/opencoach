# Level 8: Dutch + dashboard inspiration (shaping notes)

## Scope
User (2026-11-22): the frontend in Dutch as well, and a look at the most used dashboards (Whoop, Garmin and others) for
inspiration in functionality and style.

## Decisions (user)
- **Language:** NL + EN with a switch in Settings, **Dutch by default**. Dates and numbers follow the language
  (`22 nov`, `7,5 km`).
- **Inspiration:** research report (`docs/design/inspiration.md`, WHOOP, Garmin Connect, Oura, Apple, Strava, …);
  the team picks the best ideas and **builds directly**, no extra choice moment.

## Decisions (main, as architect)
- Frontend-only for the language: the backend returns codes, all copy lives in `frontend/` (`lib/*Copy`, `call.ts`,
  `journalText.ts`, components). Garmin activity names are shown as Garmin sends them.
- No i18n dependency unless the lead shows it is needed: a typed dictionary per language (`en` must satisfy the
  `nl` type so a missing key fails `tsc`), language in a cookie (`gc-lang`, default `nl`) so server components render
  it, `<html lang>` follows, `Intl` with `nl-NL` / `en-GB`.
- Catalogues (`docs/adr/0009-body-parts.json`, `0010-journal-items.json`) get Dutch labels in the frontend dictionary,
  ids unchanged.
- Tone: informal Dutch ("je"), short, plain. Garmin's own names stay (Body Battery); glossary in
  `docs/design/glossary-nl.md` (HRV, rusthartslag, slaap, belasting, herstel, …).
- Existing tests keep running in English (test setup sets `en`); new tests cover the switch, the cookie, Dutch
  formatting and a missing-key type check. Test count must not drop.
- Page budgets (`docs/design/system.md` section 5) also hold in Dutch at 360/390 (Dutch is ~15-30% longer).
- Process (retro 011): lean. Main acts as architect; one frontend lead now (`fe-l8`); backend only if a picked idea
  needs data (`be-l8`). Main closes the level.
