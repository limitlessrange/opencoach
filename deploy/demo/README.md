# The OpenCoach demo server

A public OpenCoach with made-up data, for App Review, for people who want to look before they install a server, and
for the app's "Probeer de demo" button (ADR 0044 §5, rulings §5.1). It runs the published images next to the stub
(the synthetic Garmin server of ADR 0006). It never holds anyone's health or Garmin data: the backend refuses to start
in demo mode with a real Garmin address, a real language model or a feedback token.

```
internet --https--> reverse proxy --> frontend (host port 30235) --/api/*--> backend --> postgres
                                                                               \--> stub (Garmin, Open Food Facts)
```

What visitors get: one shared account (`demo`), every screen, the coach with the built-in fake model. What they
cannot do (403 `DEMO_READ_ONLY`, "Niet beschikbaar in de demo"): change the password, log everyone out, manage
users, set a Garmin key, link a model, Mealie or a calendar, register push, send feedback. Everything they enter is
visible to the next visitor until the nightly reset; the login page says so.

## One-time setup (the server's owner)

1. **Images.** CI publishes `opencoach-stub` next to `opencoach-backend`, at night when `main` is green. A new ghcr package
   starts private: on GitHub, *Packages* › `opencoach-stub` › *Package settings* › *Change visibility* › *Public*
   (as the other two).
2. **DNS** (at the domain's registrar): an `A` record `demo` to the server's public address, or a `CNAME` to a name
   that already points there.
3. **On the server:**
   ```bash
   mkdir -p ~/opencoach-demo && cd ~/opencoach-demo
   # copy deploy/demo/compose.yml and deploy/demo/demo.env.example from this repo into this folder, then:
   cp demo.env.example demo.env && chmod 600 demo.env
   # fill in demo.env: DEMO_PASSWORD (openssl rand -base64 18) and DEMO_HOST
   docker compose --env-file demo.env up -d
   docker compose --env-file demo.env ps     # all four up, backend "healthy" after about two minutes
   docker logs opencoach-demo-backend-1 2>&1 | grep -i demo
   ```
   The log says `Demo mode: the database was wiped and is built again (ADR 0044 §5.1)`.
4. **Reverse proxy** (Nginx Proxy Manager): a *Proxy Host* for `DEMO_HOST`, scheme `http`, forward to this host's
   Docker bridge address (`172.17.0.1`) port `30235`, a Let's Encrypt certificate, *Force SSL* and *HTTP/2* on. Photos
   need `client_max_body_size 5m;` under *Advanced* (as in `deploy/README.md`). Keep port 30235 closed on the router.
5. **Check:** `curl -s https://<DEMO_HOST>/api/auth/session` shows `"demo":{"username":"demo",…}`; log in on the web;
   in the app tap *Probeer de demo*.

## Day to day

| | |
|---|---|
| Nightly reset | automatic: the backend exits at 04:30 (Europe/Amsterdam) and `restart: always` starts it; every start wipes the database and syncs the made-up data again (about two minutes) |
| Reset now | `docker compose --env-file demo.env restart backend` |
| Update | as the other stacks: `pull` + `up -d` (or the server's nightly updater) |
| New password | change `DEMO_PASSWORD` in `demo.env`, `up -d`; update App Store Connect's sign-in fields |
| Stop it | `docker compose --env-file demo.env down` (the volume holds only made-up data) |

## App Review

App Store Connect › the app › *App Review Information*: *Sign-in required* on, username `demo`, the password from
`demo.env`. *Notes*:

> OpenCoach is a client for a server the user runs themselves. To review without a server, tap "Probeer de demo" on
> the first screen, or enter the server https://demo.opencoach.nl with the account above. The demo uses made-up data
> and is reset every night. Settings that would change the shared account or reach other servers answer "Niet
> beschikbaar in de demo".

The password lives only in `demo.env` on the server, App Store Connect and the owner's password manager; never in
this repo or the app.
