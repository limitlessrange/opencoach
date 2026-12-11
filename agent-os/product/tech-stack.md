# Tech Stack

## Frontend

- **Next.js** (React, TypeScript) for the dashboard UI
- A charting library for trends and session graphs (to be chosen)

## Backend

- **Kotlin + Spring Boot** (the creator is a Java/Kotlin backend developer)
- Responsibilities:
  - The Garmin client: exchange the key for a token, cache the token, call the REST endpoints
  - Scheduled sync jobs
  - Parsing FIT files
  - Calculating metrics: baselines, readiness, acute and chronic load, trends
  - A REST API for the frontend
- Keep the Garmin integration in its own module, separate from the domain logic
- **Garmin FIT SDK (Java)** to parse activity files

## Database

- **PostgreSQL**: relational and time-series data (daily metrics, activities, check-ins). Store each raw Garmin response as `jsonb` next to the parsed columns.

## Garmin Integration

- **Garmin Personal API**, base URL `https://personal.connectapi.garmin.com`. Details are in `garmin-api-research.md`.
  - Self-service API key, which is exchanged for a 24-hour bearer token. There are no refresh tokens, so request a new token with the key.
  - **Read-only and pull-based**: no webhooks, so no public endpoint is needed. The app syncs on a schedule.
  - For personal use only: each user runs their own copy with their own key.
- Keep the key outside the repo, in an environment variable or a key file with `chmod 600`.

## Other

- Hosting: to be decided. Self-hosted or local to start (e.g. Docker Compose with the backend, frontend and Postgres).
- AI insights (Phase 2): an LLM API, to be decided (check Garmin's data terms first)
