# ADR 0013: History series for explained charts

- Status: accepted (main as architect, 2026-11-22). Needed by design v2 (`docs/design/v2/system.md` §7 ExplainedChart
  and §8: fixed ranges 7 d / 4 w / 3 m / 1 j, small multiples of the last 14 nights, the Dagen list with a score per
  day). Today `/api/dashboard` only carries 7-day series per metric.

## Contract (additive, new endpoint; codes and numbers only, all copy in the clients)
`GET /api/history?days=N` with N in {7, 28, 90, 365} (default 28; anything else -> 400 problem+json), ending at the
server's today (sync zone, ADR 0004). Response:
```json
{ "from": "2026-10-26", "to": "2026-11-22",
  "days": [ { "date": "2026-11-22", "readinessScore": 66, "readinessBand": "MODERATE", "readinessStatus": "OK",
              "sleepScore": 64, "sleepSeconds": 26700, "hrv": 46, "restingHr": 55, "bodyBatteryAtWake": 52,
              "loadRatio": 1.18 } ],
  "bands": { "SLEEP": {"status": "IN_RANGE", "low": 66.0, "high": 82.0, "source": "SD28"}, "HRV": {...},
             "RESTING_HR": {...}, "BODY_BATTERY": {...}, "LOAD": {...} } }
```
- `days`: one entry per calendar date from `from` to `to`, oldest first; every value nullable (Garmin did not report
  it / readiness not OK -> `readinessScore` null and `readinessStatus` the ADR 0004 status code).
- Values are exactly what `/api/dashboard?date=` reports for that date (same rounding): `sleepScore`, `hrv`
  (last night), `restingHr`, `bodyBatteryAtWake`, readiness score/band/status, load ratio (2 decimals).
- `bands`: TODAY's ranges, identical to `/api/home` `ranges` (ADR 0011 §1), so the chart's "jouw normaal" band
  matches every other screen. Not a per-day band.
- Computed with the batched `DashboardService.dashboards(dates)` (5 reads for any N); no new table, no migration.
- Performance: N=365 must answer < 1 s on the stub's 130 days and on a 365-day fake (test asserts query count, not time).
