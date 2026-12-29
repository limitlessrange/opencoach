# References for Week planner + coach

## Guardrail inputs (reuse, never re-derive)
- **Today's call:** `backend/core/src/main/kotlin/dev/garmincoach/core/call/TodayCall.kt` (`decide`; WEEK_CAREFUL cap
  `:115`), `call/CallModels.kt:16` (`CallLevel`), `:146` (`Call`).
- **Weekly verdict:** `core/fitness/WeekVerdictService.kt`, `core/fitness/WeekModels.kt` (`WeekVerdicts`, `WeekCall`).
- **Strength holds:** `core/strength/StrengthCoach.kt` (HOLD / HOLD_WEEK), `StrengthModels.kt:128` (`HoldRule`).
- **Pain-aware:** `core/bodycoach/BodyCoach.kt` (`SuggestionMode`), `BodyCoachService.kt`.
- **Load ratio:** `core/dashboard/DashboardService.kt:170`, `TodayCall.SAFE_MAX_LOAD_RATIO`.
- **Check-in:** `core/checkin/CheckIn.kt` (energy only, tiers), `CheckinService.kt`, `app/web/CheckinController.kt`.

## Plumbing
- **Per user:** `app/persistence/UserScope.kt`, `app/web/UserScopeFilter.kt`, `app/web/RequestUser.kt`; RLS pattern
  `app/src/main/resources/db/migration/V13__multi_user.sql:56`.
- **Sync streams:** `core/sync/SyncStream.kt`; scheduler `app/scheduling/SyncScheduler.kt`.
- **Outbound HTTP pattern:** `garmin-client/.../GarminPersonalApiClient.kt:38` (JDK HttpClient).
- **Write-only secret flow to copy:** `app/connection/UserKeyStore.kt`, `app/web/GarminConnectionController.kt`.
- **Reads:** `core/port/OverviewQueries.kt`, `app/persistence/JdbcOverviewQueries.kt`.

## Clients
- **Web:** nav `frontend/components/ui/AppShell.tsx:13`, labels `frontend/lib/i18n/nl/common.ts`; settings
  `frontend/app/settings/page.tsx`, `frontend/components/GarminConnectionCard.tsx` (write-only key form);
  `frontend/lib/api.ts`; check-in `frontend/components/home/CheckInPanel.tsx`; week page precedent
  `frontend/app/presteren/week/page.tsx` (ADR 0020).
- **App:** `mobile/iosApp/GarminCoach/GarminCoachApp.swift:14` (`AppTab`), Compose screens
  `mobile/ui/src/commonMain/kotlin/dev/garmincoach/mobile/ui/screens/`, API `mobile/shared/.../api/GarminCoachApi.kt`,
  stores `mobile/shared/.../state/Stores.kt`, `mobile/ui/.../AppHost.kt`.
- **Design:** `docs/design/v4/system.md`, `docs/design/glossary-nl.md`.
- **Words parity precedent:** ADR 0020 §7 and its parity tests in both clients.
