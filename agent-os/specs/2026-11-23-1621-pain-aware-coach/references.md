# References for the pain-aware coach
- Body log + episodes: `backend/core/.../core/body/{BodyModels,BodyPart,BodyEpisodes,BodyService,PainPatterns}.kt`,
  ADR 0009, `docs/adr/0009-body-parts.json`.
- Open spots / healing: `core/status/HealingRules.kt` (`spots`), `HealingService.kt`, ADR 0014 §3.
- Strength advice seams: `core/strength/StrengthCoach.kt` (`adviceOf` ~163-182, `openFilter` ~77), `StrengthService.kt`,
  ADR 0015.
- Journal (STRETCHING item, parts for massage/physio): `core/journal/`, ADR 0010.
- Clients: web `components/status/SpotView.tsx`, `components/strength/{StrengthView,AdviceList}.tsx`; app
  `screens/journal/{BodyPage,SpotPage}.kt`, `screens/strength/StrengthScreen.kt`.
- Contract fixtures pattern: `docs/adr/0015-fixtures/` and their copies in web/app tests.
