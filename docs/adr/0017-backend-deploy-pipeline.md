# ADR 0017: Backend delivery (GitHub Actions publishes, Dockwatch deploys)

- Status: accepted (2026-11-24). The user asked for a pipeline that deploys the backend to their home server, which
  runs Dockwatch for nightly container updates. Choices made with the user: a public image on ghcr.io, x86-64 only,
  no database backup in the pipeline. A first version with a self-hosted runner was judged too heavy for a home server.

## Decision
(Where and when the gates run: rulings D2 and D3 below replace parts of 1 and 2.)
1. **Two jobs in `.github/workflows/backend.yml`, both on GitHub-hosted runners.** `verify` runs `./gradlew build`
   (warnings = errors, all tests including Testcontainers) for pushes and pull requests that touch `backend/`,
   `docs/adr/` (the shared case files the tests load) or the workflow. `publish` needs `verify` and runs only for `main`
   (push or manual run). It builds `backend/Dockerfile` for `linux/amd64` and pushes
   `ghcr.io/<owner>/garmincoach-backend:latest` and `:<commit sha>` with the workflow's own `GITHUB_TOKEN`
   (`packages: write`). There are no other secrets.
2. **The server pulls; GitHub never connects to it.** Dockwatch on the server follows `:latest` and recreates the
   backend container. There is no runner, SSH key or server address in GitHub, and no inbound port.
3. **Public image.** The image holds the compiled backend and no secrets. Being public, it needs no registry login on
   the server. The repository itself stays private.
4. **Own compose file, `deploy/backend/compose.yml`** (project `garmincoach-server`). It runs Postgres (no published
   port, password required from the env file) and the backend from the published image. It is separate from the
   repo-root `docker-compose.yml`, so dev/stub services and dev credentials never reach the server. Only variables
   named in the file reach the containers. The server needs this file and `backend.env` (0600), but no checkout.
5. **Pin to roll back.** `BACKEND_TAG` (default `latest`) selects the image. A commit sha pins that version, and
   Dockwatch does not update a fixed tag.
6. **Health is visible, not gated.** The compose healthcheck asks `/actuator/health` over bash `/dev/tcp`, because the
   JRE image has no curl. `UP` includes the database check. Dockwatch shows the state, but it does not roll back an
   unhealthy update.
7. **Single instance (ADR 0001).** A recreate stops the old container before it starts the new one, so two backends
   never sync at the same time.

## Unchanged
The `/api` Host/Origin/JSON filter (ADR 0002 section 6). On the server it defaults to the app's loopback allowlist,
and the API is published on `127.0.0.1` unless `BACKEND_BIND` is set. Opening it to a LAN or VPN goes through the
existing `GARMINCOACH_SECURITY_ALLOWED{HOSTS,ORIGINS}` settings. The Garmin key is never in the image, the workflow
or GitHub secrets: it is entered in the UI (the `garmin-key` volume) or set in the server env file.

## Consequences
- There is no backup in the pipeline (the user's choice). A bad migration cannot be undone by pinning an older tag,
  because Flyway refuses a newer schema. Fix forward instead.
- An update lands when Dockwatch runs, not at merge time. To update right away, run `compose pull` and `up -d`.
- The package has to be made public by hand once, after the first publish (GitHub creates it private).
- The frontend is not delivered by this pipeline. It can follow the same pattern later.

## Rulings
- **D1 (lead, 2026-12-01, the user asked for fast deployments and to work from the server):** updates stay pull
  based. GitHub still never connects to the server: no SSH deploy, no webhook, no self-hosted runner. Dockwatch checks
  the two GarminCoach containers every 5 minutes instead of nightly, so a merge to `main` is live in about 15 minutes.
  The server becomes the place the user works from. The Mac's local stack (`tools/run-local.sh`) moves over once with
  a `pg_dump` and `pg_restore` (`deploy/README.md`, "Moving your data from the Mac to the server"). The Mac's sealed
  secrets do not move with it (`secrets.key` is per machine): the model key is entered again.
- **D2 (lead, 2026-12-06, the owner chose the hard cap; replaces D1's "no self-hosted runner"):** GitHub's hosted
  minutes ran out (payment/spending limit) and the owner does not want to pay; another machine is not an option. The CI
  jobs run on a self-hosted runner on the owner's server (`deploy/runner/`), under the owner's rule that the server must
  never be in danger: one container holds the runner AND its own Docker engine, so everything a job starts (Gradle, Node,
  Testcontainers' Postgres, image builds) sits under its hard limits: 3 GB RAM with no swap, at most 2 cores at the
  lowest CPU priority, `oom_score_adj` 1000 (the first process the kernel kills), a pid limit, a daily prune. The worst
  case is a failed or slow CI run. Deployment is unchanged: the runner only pushes images to ghcr.io and Dockwatch still
  pulls them; GitHub still never connects to the server (the runner polls GitHub). The test jobs compile with a big
  Gradle heap, stop that daemon and then test with a small one next to the 1.5 GB test JVM, so they fit the 3 GB; jobs
  run one after another. Private repo and push-only triggers, so no outside code runs on the runner.
- **D3 (lead, 2026-12-15, the owner: "is it not wiser to run the checks on the laptop and then go to main once?";
  replaces the triggers of decision 1, for backend and frontend):** the gates run on the maintainer's machine before
  main, and once a night on Linux before publishing.
  - *Why.* Since 2026-12-07 the runner spent 1,705 minutes on gates and 130 on publishing. 143 gate jobs: 140 passed, 3
    were cancelled, none failed. The same commit was often tested on its branch and again on main, and about half of the
    time went to code that had not changed. The runner needs ~28 min for the backend gates that the laptop does in ~6.5,
    with one job at a time, so a busy day queued for hours.
  - *Before main.* `tools/verify.sh` runs the checks whose input files differ from `origin/main`, on the merged commit,
    and keeps a receipt per check, keyed by the content of those files. A pre-push hook (`tools/install-hooks.sh`)
    refuses a push to main without them. It is a guard against forgetting, not against intent (`--no-verify` exists);
    the nightly run is the independent check. The mobile app has no CI job: this is its only gate.
  - *At night.* `backend.yml` and `frontend.yml` run on main at 19:17 and 19:23 UTC (until 2026-12-23: 23:17 and 23:23. GitHub
    started them 2 h 40 to 4 h 40 late on 17 to 23 December, and 11 h once, so the images often came after the update; #107).
    What reaches main after the real start waits for the next night. A run skips its gates when none of
    its input files changed since its last green run on main. `publish` needs the gates of the SAME run to be green, so
    nothing untested is published; a red night keeps the old `:latest`. The server updates at 04:00, so a merge is live
    the next morning, as before.
  - *By hand.* `gh workflow run <workflow> --ref main` tests and publishes at once; on another branch it only tests.
    Pull requests still run the gates: the public repo needs that.
  - *Consequences.* `:<sha>` images exist only for the commits a run published, not for every commit on main. A
    Linux-only failure shows up the next night instead of before main; changes that only Linux can prove (workflows,
    Dockerfiles, heap, `buildSrc`) therefore run by hand on their branch first. GitHub stops schedules in a PUBLIC repo
    after 60 days without activity; the private repo is not affected.
