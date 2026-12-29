# Level 8 ideas picked by main (the user asked to build them directly), from docs/design/inspiration.md section 3

Style: direction **A "Field almanac"** (evolve paper-and-ink) with B's style-neutral pieces: band-under-value rows.
No new colour tokens except ONE muted band fill (`--c-band-usual`, light+dark, edges >= 3:1), decided by the designer.

| # | Idea | Where | Backend? |
|---|---|---|---|
| 1 | **Contributors against your band**: sleep, HRV, resting HR, Body Battery at wake, load: a dot on a short "your usual" band (28-day mean ± 1 SD, the SD we already use for verdicts) + one word (binnen je normaal / lager / hoger dan normaal). One line under the call ("HRV lager dan normaal, slaap binnen je normaal") and the full rows on Day details, replacing the arithmetic as the first explanation (arithmetic stays one tap deeper). | Today (1 line), Day | additive: band low/high per factor if not already derivable from the existing fields |
| 5 | **Trends in words**: 4-6 rows on Day details "Rusthartslag: dalend (laatste 30 dagen vs 6 maanden)" with arrow glyph and both numbers; "nog te weinig data" below N. | Day | yes: long-window averages (ADR 0011) |
| 6 | **Effect size words + N rule on What works**: duidelijk / klein / geen effect, and the minimum-N rule + one caveat line, for workout and journal cards. Thresholds stay ADR 0008/0010 (no change in maths). | What works | no (existing fields) |
| 8 | **Rest is a success**: when yesterday's call said rest/easy and you did (no or light load), and this morning is back in range, say so as a reason line. Never a streak. | Today | yes: small rule in the call (ADR 0011, verdict parity file updated) |
| 9 | **"Wat is dit?" disclosures** (3 sentences) next to readiness, the band rows and the effect cards. | Day, What works | no |
| 10 | **Warming-up state**: "Je normaal heeft nog N nachten nodig" instead of a score/band when the baseline is short. | Today, Day | uses existing counts if exposed, else additive field |
| 13 | **Sleep feedback in words**: Garmin's sleep score feedback/insight codes (if present in stored `raw`; check `docs/garmin/personal-api-schemas.txt`) mapped to our own short NL/EN sentences under "Afgelopen nacht". | Day | additive field (code only; copy in frontend) |

Deferred to a later level (recorded in docs/next-levels.md): 2 today's concrete target, 3 load path, 4 week in words,
7 24 h day timeline, 11 effort number per workout, 12 vitals bands (new endpoints), 14 pain budget.

Rules: page budgets in docs/design/system.md hold (Today ≤1,690, first screen ≤640 at 390; Day's exception may not
grow by more than the band rows replace), NL + EN copy for everything, no LLM, no verdict colours outside verdicts.
