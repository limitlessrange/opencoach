# Level 7: Journal — Shaping Notes

## Scope

Log non-watch events (sports massage, sauna, alcohol, stressful day, …) and see their effect on recovery, the
body log and same-day Body Battery; plus auto-discovery of notable moments from Garmin's own Body Battery events,
which the user labels with one tap.

User (2026-11-21): things like a sports massage should be trackable too, since they say something about high or low
stress, a bit like Whoop does. Then: an auto-discover function that checks spikes, and whether an LLM integration
(e.g. a Google API) is an option for that.

## Decisions (user)

- Standard list: recovery care (sports massage, sauna, stretching/mobility, physio, foam rolling, cold shower/ice
  bath), lifestyle (alcohol, late caffeine after 14:00, late heavy meal, screen in bed), stress & mood (stressful
  day, travel, ill/getting ill). No own items yet.
- Log for today and yesterday (the 2026-11-21 massage must still be loggable).
- Optional body parts for massage, physio, foam rolling.
- Auto-discovery: detect + the user labels; never auto-decide.
- No LLM: no Garmin data leaves the machine.
- Team as before (arch-l7, be-l7, fe-l7 + designer review). Budget ≤ $90eq, Opus ≤ 55%, main ≤ 10%.

## Context

- **Data found (aggregate, real DB):** Body Battery events in `body_battery.raw->bodyBatteryActivityEvent`
  (RECOVERY 79, STRESS 10, NAP 13, ACTIVITY 53, SLEEP 127 over ~127 days); intraday HR ~540 samples/day in
  `daily_heart_rate.raw->heartRateValues`; NO intraday stress series in the Personal API; ~6 BB points/day.
- **Product alignment:** USP pillar 1 (personal cause and effect) and 3 (honest N); design rules in
  `docs/design/system.md`.

## Standards Applied

Same list as Level 5 (`standards.md`), incl. migrations (V8) and the Level 6 design system.
