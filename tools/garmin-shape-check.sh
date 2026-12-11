#!/bin/bash
# Real-data check (agent-os/standards/process/verification.md, "Garmin real data"): compare every stored Garmin `raw`
# with the EFFECTIVE spec. Output = schema paths + counts only. The export holds personal data and is always deleted.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
spec="$root/backend/garmin-client/build/openapi/garmin-personal-api.effective.json"
[ -f "$spec" ] || (cd "$root/backend" && ./gradlew -q :garmin-client:applyGarminSpecDeviations)
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
for q in daily_summary:raw:UserDailySummaryV2DTO sleep:raw:DailySleepDTO hrv:raw:HrvSummaryDTO \
         body_battery:raw:BodyBatteryDailyReportDTO stress:raw:MultiValueWellnessChartItemDTO vo2_max:raw:MaxMetDTO \
         heart_rate_zones:raw:HeartRateZonesDTO fitness_age:raw:FitnessAgeDTO daily_heart_rate:raw:DailyHeartRateDTO \
         activity:summary_raw:SummarizedActivityDTO activity:detail_raw:ActivitySummaryDTO; do
  IFS=: read -r t c s <<<"$q"
  (cd "$root" && docker compose exec -T postgres psql -U garmincoach -d garmincoach -At \
     -c "SELECT coalesce(json_agg($c),'[]') FROM $t WHERE $c IS NOT NULL") > "$tmp/$t.$c.$s.json"
done
python3 -I "$root/tools/garmin_shape_check.py" "$spec" "$tmp" --allow-local-datetime
