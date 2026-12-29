# Level 9: iPhone/iPad app (KMP + Compose Multiplatform) and design v2

User (2026-11-22, paraphrased): asked for Kotlin Multiplatform with iPhone and iPad apps, after the current work is
done. A team of UX and UI designers comes up with a great design using the latest design principles (no generic
Claude-style UI), looking at the big platforms (Apple, Garmin, Fitbit, Whoop and others); the team decides without
further input from the user. The app must be clear and great to use, with explainable graphs.

Decisions (main, user away; no questions allowed):
- ADR 0012: `mobile/` KMP build (shared + ui + iosApp), REST contract unchanged, Origin `app://garmincoach`, Garmin
  key stays web-only, LAN HTTP only, NL default.
- Design: a workflow team (3 researchers -> 3 competing concepts with mockups -> critic panel -> synthesis) writes
  `docs/design/v2/` (system.md binding for the app). Must not look like Claude's UI or generic AI UI (so it also
  moves away from the current cream/serif web look).
- Order: design and the technical foundation run in parallel (no screen is built twice); then the screens are built
  on the v2 system; then (if time) the web gets the v2 look.
- Process (retro 012): main leads directly; one foundation agent (opus) with milestone messages; workflows for fan-out.

Steps: 1 spec + ADR 0012 · 2 design workflow + foundation (parallel) · 3 screens on v2 (workflow, per screen group,
review) · 4 verify (gradle, xcodebuild, simulator screenshots iPhone + iPad on the stub) · 5 merge, README, retro 013.
