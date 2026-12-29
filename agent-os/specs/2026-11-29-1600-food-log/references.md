# References for Food log

- ADR 0021 planner and coach: `backend/core/src/main/kotlin/dev/garmincoach/core/planner/`
- Single structured model call: `WeekPlannerService.modelDraft`, `PlanParser`, `json/MiniJson.kt`
- Mealie client: `backend/app/src/main/kotlin/dev/garmincoach/app/mealie/MealieClient.kt` (calories parse at :122)
- Outbound HTTP rules: `backend/app/src/main/kotlin/dev/garmincoach/app/integrations/OutboundHttp.kt`, `UrlPolicy.kt`
- Weight trend: `backend/core/src/main/kotlin/dev/garmincoach/core/weight/`
- Daily summary mapping: `GarminClientDataSource.kt:62-89`, `JdbcWellnessRepository.kt:39-75`, `V1__initial_schema.sql:8-26`
- Clients: `frontend/components/week/`, `frontend/components/home/CheckInPanel.tsx`, `mobile/ui/.../screens/plan/`
