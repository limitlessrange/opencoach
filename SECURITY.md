# Security policy

OpenCoach holds health data and Garmin keys. Please report vulnerabilities privately.

## How to report

Use GitHub's **Report a vulnerability** button on this repository's *Security* tab (private vulnerability
reporting). Never open a public issue or pull request for a security problem. Include what you found, how to reproduce
it (with synthetic data: the stub stack needs no real key), and what an attacker could do with it.

You get an answer on a best-effort basis; this is a volunteer project with no bug bounty. When a fix is published, the
advisory credits you unless you ask otherwise.

## Supported versions

Only the latest `main` (the `:latest` images) gets fixes. Self-hosters update with `docker compose pull && docker
compose up -d` (see deploy/README.md).

## In scope

- The `/api` Host/Origin/JSON filter against DNS rebinding and cross-site requests (ADR 0002 §6).
- Login, sessions, invites and per-user data isolation (ADRs 0018, 0019: row-level security).
- Handling of Garmin keys, model keys and other stored secrets (written once, never returned, encrypted at rest).
- Requests the server makes on a user's behalf: calendar feeds, Mealie, model endpoints, Open Food Facts (SSRF).

## Out of scope

- Problems that need an attacker who already has the server's shell, its `backend.env` or its database.
- Denial of service against a single self-hosted instance through sheer request volume.
- Findings in Garmin's own services: report those to Garmin.
