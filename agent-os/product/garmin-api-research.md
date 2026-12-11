# Garmin API Research

_Researched 2026-11-18._

## Which API we use: the Garmin Personal API

Garmin has two developer offerings:

| | **Personal API** (we use this) | **Connect Developer Program** (business: Health, Activity and Training APIs) |
|---|---|---|
| Access | Self-service key at <https://connect.garmin.com/app/settings/personalApiToken> | Application and approval required. **New applications are paused** (since roughly spring 2026). |
| Who | One person, their own data only | Commercial apps with many users (OAuth) |
| Delivery | **Pull** (REST GET) | Push / ping (webhooks) |
| Write access | None (read-only) | The Training API can push workouts to the watch |

**Terms of the Personal API:** the key may be used only by you, with tools you build or run for your own use. It may not be sold or shared, and it is "not intended for commercial applications serving multiple end users". So "others later" means each person runs their own GarminCoach with their own key. A hosted multi-user product would need the business program, which isn't accepting applications right now.

## Authentication

1. Create a key in Garmin Connect (web): Settings → Personal API Key. It's shown **once**. Choose how long it's valid: 30, 90 or 180 days, or 1 year. Garmin emails a reminder about a week before it expires. Only one key can exist at a time.
2. Exchange the key for a bearer token:
   `POST https://personal.connectapi.garmin.com/personalapitoken-service/personal-api/personal-api-key/token`
   with the header `Authorization: ApiKey <key>`
3. The token is a JWT, valid for **24 hours** (or until the key expires). There are **no refresh tokens**: request a new token with the key. Cache it and renew it when there's less than about 1 hour left (use the `exp` claim). On a `401`, get a new token once.

Rate limits aren't published. Garmin may throttle requests without notice, so sync carefully and keep a local copy of the data.

## Endpoints (all GET, base URL `https://personal.connectapi.garmin.com`)

Source: the official OpenAPI spec (v1.0.0) embedded in Garmin's Swagger docs page, and the official client [garmin/connect-personal-api-python](https://github.com/garmin/connect-personal-api-python).

| Area | Endpoint | Range limit per call |
|---|---|---|
| Daily summary | `/usersummary-service/v2/dailysummaries` | up to 1 year |
| Daily summary (single day) | `/usersummary-service/usersummary/daily` | 1 day |
| Sleep (detail) | `/sleep-service/sleep/dailySleep?date=` | 1 day |
| Sleep (summaries) | `/sleep-service/sleep/dailySleepSummariesByDate` | 31 days |
| HRV (night detail) | `/hrv-service/hrv/{date}` | 1 day |
| HRV (summaries) | `/hrv-service/hrv/daily/{from}/{to}` | range |
| Body Battery | `/wellness-service/wellness/bodyBattery/reports/daily` | 31 days |
| Heart rate (day) | `/wellness-service/wellness/dailyHeartRate?date=` | 1 day |
| Stress | `/usersummary-service/stats/stress/daily/{start}/{end}` | 28 days |
| Steps | `/usersummary-service/stats/steps/daily/{start}/{end}` | 28 days |
| SpO2 | `/wellness-service/wellness/daily/spo2acclimation/{date}` | 1 day |
| VO2max | `/metrics-service/metrics/maxmet/daily/{start}/{end}` | range |
| Fitness age | `/fitnessage-service/fitnessage/v2/{date}` | 1 day |
| HR zones | `/biometric-service/heartRateZones/v2` | n/a |
| Activity search | `/activitylist-service/activities/search/activities` | paged |
| Activity detail | `/activity-service/activity/{id}` | n/a |
| Activity workouts | `/activity-service/activity/{id}/workouts` | n/a |
| Activity file | `/download-service/files/activity/{id}` (original file, usually FIT) | n/a |
| Activity types | `/activity-service/activity/activityTypes/simple` | n/a |
| Wellness activities | `/wellnessactivity-service/activity/summary/range/{from}/{until}` | range |
| Other | hydration, weight, weight goals, nutrition logs, menstrual cycle, profile settings | |

## What's available for our MVP

### ✅ Available

- **Sleep score**: `sleepScores` holds the overall score and its components (0–100, with a label of EXCELLENT, GOOD, FAIR or POOR, and the optimal range). Also available: `sleepScoreFeedback` and `sleepScoreInsight`, and sleep stages (`deepSleepSeconds`, `lightSleepSeconds`, `remSleepSeconds`, `awakeSleepSeconds`). Plus `sleepNeed` (baseline vs. actual, adjusted for HRV, training and sleep history), `avgSleepStress`, respiration and SpO2 during sleep, and `bodyBatteryChange`.
- **HRV status**: `lastNightAvg`, `weeklyAvg`, `lastNight5MinHigh`, `status` (POOR, LOW, UNBALANCED or BALANCED), a **baseline** range (`lowUpper`, `balancedLow`, `balancedUpper`), a feedback phrase, and 5-minute readings through the night.
- **Body Battery**: charged and drained values, highest and lowest, value at wake time, during sleep, and events per activity (`bodyBatteryImpact`).
- **Resting HR**: `restingHeartRate` and `lastSevenDaysAvgRestingHeartRate`.
- **Stress**: average and maximum, and time spent at rest, low, medium and high stress.
- **Intensity minutes**: moderate and vigorous, plus the goal.
- **VO2max**: `vo2MaxValue` and `vo2MaxPreciseValue`, per day.
- **Fitness age**.
- **Per activity**: aerobic and anaerobic `trainingEffect` (with messages such as `IMPROVING_ANAEROBIC_BASE`), `trainingEffectLabel`, `activityTrainingLoad`, `hrTimeInZone_1..5`, average and max HR, **`recoveryHeartRate`**, respiration, stamina, `bodyBatteryImpact`, and splits.
- **Full time series per activity** (HR every second, etc.) by downloading the **FIT file**. Garmin's FIT SDK has an official Java library, so we can parse it in Kotlin.

### ❌ Not available (confirmed: not in the spec)

- **Training Readiness**
- **Training Status** (productive, maintaining, overreaching, …)
- **Recovery time**
- **Acute load / load ratio / load focus**
- Any write access, such as pushing workouts to the watch

**What this means for us:** we work these out ourselves from data that *is* available. That fits what GarminCoach is meant to be anyway: a transparent readiness check you can compare with how you actually feel.

- **Readiness estimate**: combine sleep score, HRV compared with its baseline range, resting HR compared with the 7-day average, Body Battery at wake, and recent load.
- **Acute and chronic load**: sum `activityTrainingLoad` per day, then take a 7-day acute total, a 28-day chronic total, and the ratio between them (ACWR).
- **Training trend**: VO2max trend, resting HR trend, HRV baseline trend and the load ratio, summed up as *getting fitter*, *stable* or *watch yourself*.

## Sync strategy

- The API is pull-only, so there are no webhooks and no public endpoint or tunnel is needed.
- A **scheduled job** in the backend: every morning (after the watch syncs overnight sleep and HRV), and every 1–2 hours during the day to pick up new activities.
- **First import**: walk backwards in chunks that respect each endpoint's range limit (for example, about 35 requests covers roughly 210 days). Store everything in PostgreSQL. Use the API only for incremental updates.
- **Store the raw JSON** (as `jsonb`) alongside the parsed columns, so new fields can be used later without fetching the data again.

## Open questions

- Rate limits are unknown. Start conservatively, and back off on `429` responses.
- How far back activity history goes is undocumented. Test with your own account.
- FIT files from the API may leave out some data compared with the file on the watch (Garmin hasn't confirmed this).
- Garmin is tightening its terms on passing Garmin data to services it hasn't approved. Keep this in mind for the Phase 2 AI insights (sending data to an LLM API).
