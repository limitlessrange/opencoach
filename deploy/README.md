# Run OpenCoach on your own server

OpenCoach is self-hosted: one instance per person or household, invite-only, every user with their own Garmin key (or
none: it also works without Garmin). There is no hosted service and no instance reports anything to the project
(ADR 0039). This folder runs the two published images with Docker Compose: `ghcr.io/limitlessrange/opencoach-backend`
and `ghcr.io/limitlessrange/opencoach-frontend`, plus Postgres. Their tags: `:latest` is the newest release (until the first
release, the newest main), `:X.Y.Z` and `:X.Y` a release, `:edge` every change on main between releases (for testers),
`:<commit sha>` one build. What each release changed, and whether it needs more than an image update, is in
[`CHANGELOG.md`](../CHANGELOG.md). A
reverse proxy (Nginx Proxy Manager, Caddy, Traefik, …) makes the web app reachable at your domain over HTTPS, and you
log in there. The decisions are in ADR 0017 (delivery), ADR 0018 (login and public access) and ADR 0039 (self-hosting).

```
internet --https--> reverse proxy --> frontend (host port 30233) --/api/*--> backend --> postgres
```

Want to look first, without a Garmin key or a server? Run the synthetic stack from the repo root (README "Quick
start"). A public demo (`demo.opencoach.nl`, and *Probeer de demo* in the app) is being set up from `deploy/demo/`
(ADR 0044 §5).

## One-time setup

**1. On the server** (any x86-64 machine with Docker and the compose plugin):
```bash
mkdir -p ~/opencoach && cd ~/opencoach
# copy deploy/compose.yml, deploy/server.env.example and deploy/backup.sh from this repo into this folder, then:
cp server.env.example backend.env
chmod 600 backend.env
# fill in backend.env: at least POSTGRES_PASSWORD, PUBLIC_HOST, OPENCOACH_SYNC_ZONE, OPENCOACH_AUTH_USERNAME/PASSWORD
docker compose --env-file backend.env up -d
docker compose --env-file backend.env ps          # postgres + backend "healthy", frontend "Up", after about a minute
```
`backend.env` explains every line. Do not change `POSTGRES_PASSWORD` later: Postgres keeps the first value. Keep the
compose project name `garmincoach-server` (the first line of `compose.yml`): the data volumes are named after it, so a
rename makes your data look gone.

**2. Reverse proxy:** send your domain over HTTPS to port `30233` of this host. No domain, or no open port? See
"Three ways to reach your server" below (Tailscale, or your own network only).
- **Where the proxy runs decides one line in `backend.env`.** Both ports answer on this machine only, because they speak
  plain HTTP and a firewall such as ufw does not stop Docker's ports:

  | Your proxy runs | `OPENCOACH_BIND` in `backend.env` | The proxy forwards to |
  |---|---|---|
  | on this machine, not in Docker | leave it out | `127.0.0.1:30233` |
  | in Docker on this machine | `172.17.0.1` (check with `ip -4 addr show docker0`) | `172.17.0.1:30233` |
  | on another machine in your network | this server's LAN address | that address, port `30233` |

  Never `0.0.0.0`: on a rented server that puts the app on the internet without HTTPS. With `172.17.0.1` the other
  containers on this machine can reach the web app too; they still need a login. No `docker0` (rootless Docker, Docker
  Desktop)? Then leave `OPENCOACH_BIND` out, connect the proxy's container to the network `garmincoach-server_default`
  and forward to `frontend:3000`.
- With Nginx Proxy Manager: add a *Proxy Host*. *Domain Names*: your `PUBLIC_HOST`. *Scheme*: `http`. *Forward
  Hostname / IP* and *Port*: from the table. *SSL*: request a Let's Encrypt certificate, turn on *Force SSL* and
  *HTTP/2*. No custom locations are needed.
- Keep ports 30233 and 30234 closed on your router: the public entry is the proxy over HTTPS. You need the backend port
  30234 only for direct calls on your own network: set `OPENCOACH_BACKEND_BIND` and `EXTRA_HOST` to this server's LAN
  address.
- Photos (ADR 0029) send up to 2.5 MB per request. If a photo fails with "413 Request Entity Too Large", raise the
  proxy's body limit (NPM: the proxy host's *Advanced* tab, `client_max_body_size 5m;`).

**3. First login:** open `https://<PUBLIC_HOST>` and log in with the admin from `backend.env`. Change your password
under *Instellingen*, then enter your Garmin key there (or choose to use OpenCoach without Garmin). Invite other people
under *Instellingen › Gebruikers*; each brings their own key.

**The coach model (optional):** without one, the coach features are off and say so, and the week plan is built from
rules only. Each user links a model in the app (*Instellingen › Coach*): any OpenAI-compatible `/chat/completions`
server with its key. A local model (for example Ollama) keeps everything on your own machines. A hosted model receives
a summary of the user's health data, and Garmin restricts passing its data to other services: that choice is yours.
The `OPENCOACH_COACH_*` lines in `backend.env` set the first user's model from the server instead.

**iPhone and iPad:** use the web app (Safari › Share › *Zet op beginscherm*; push notifications work there), or build
the native app yourself from `mobile/` with your own Apple team (`mobile/README.md`). In the app, the server address is
`https://<PUBLIC_HOST>`; log in with the same username and password.

**Notifications in the app** (not the web app's) go from your server to the project's relay, `push.opencoach.nl`, and from
there to Apple: Apple takes them only from whoever holds the app's key. Your server encrypts the text and only the phone can
read it. There is nothing to set up, and your server contacts the relay only once somebody turned notifications on in the app.
`OPENCOACH_PUSH_RELAY=off` in `backend.env` turns it off. An app you build yourself needs a relay of your own
([`deploy/relay/`](relay/README.md)): the project's key works only for the project's app.

## Three ways to reach your server

The web app needs HTTPS: its login cookie is `Secure` (a browser keeps it only over HTTPS), and the server takes a
change (a login, a save) only from the page at `https://<PUBLIC_HOST>` or from the app. Push notifications on the web need
HTTPS as well. Only the iPhone/iPad app may use plain HTTP, and only on your own network.

**Allowed hosts.** `compose.yml` sets the two lists the server checks on every `/api` request (ADR 0002 §6, against DNS
rebinding and requests from other sites), from `backend.env`:

| Setting | Value |
|---|---|
| `OPENCOACH_SECURITY_ALLOWEDHOSTS` | `localhost`, `127.0.0.1`, `backend`, `PUBLIC_HOST` and, if set, `EXTRA_HOST` |
| `OPENCOACH_SECURITY_ALLOWEDORIGINS` | `https://<PUBLIC_HOST>` and the app (`app://garmincoach`) |

So `PUBLIC_HOST` must be exactly the name in the browser's address bar, without `https://` and without a port. Any other
name gets "403" and a line such as `Rejected POST /api/auth/login: origin` (or `host`) in the backend's log. Do not set these two lists in
`backend.env`: `compose.yml` sets them, and its value wins.

**A. A reverse proxy with a certificate** (your own domain; step 2 above). Nginx Proxy Manager is described there. With
Caddy, which gets and renews the Let's Encrypt certificate itself (ports 80 and 443, TCP and UDP, of the router go to Caddy), the whole
`Caddyfile` is:
```
coach.example.com {
	reverse_proxy 127.0.0.1:30233
}
```
Caddy in Docker: forward to the address from the table in step 2; without `docker0` (rootless Docker, Docker Desktop),
connect Caddy's container to the network `garmincoach-server_default` and write `reverse_proxy frontend:3000`. Caddy has no
body limit, so photos need nothing extra.

**B. Tailscale** (no domain, no open port; only your own devices). Install [Tailscale](https://tailscale.com) on the server
and on every phone and computer that uses OpenCoach, in one tailnet. In the admin console, under *DNS*: turn on
*MagicDNS* and, under *HTTPS Certificates*, *Enable HTTPS* (your machine names then appear in the public certificate
log). On the server:
```bash
tailscale serve --bg 30233          # https://<machine>.<tailnet>.ts.net -> 127.0.0.1:30233, also after a reboot
tailscale serve status              # shows the name
```
Set `PUBLIC_HOST=<machine>.<tailnet>.ts.net` in `backend.env` (leave `OPENCOACH_BIND` out, and remove it if step 2 set
it: Tailscale forwards to `127.0.0.1`) and run
`docker compose --env-file backend.env up -d`. The web app and the app then use `https://<machine>.<tailnet>.ts.net`,
while Tailscale is on. To stop: `tailscale serve --https=443 off`.

**C. Your own network only** (the iPhone/iPad app, no HTTPS). Set the server's LAN address twice in `backend.env`,
`OPENCOACH_BACKEND_BIND=192.168.1.20` and `EXTRA_HOST=192.168.1.20`, run `up -d`, and enter `http://192.168.1.20:30234` in
the app. `PUBLIC_HOST` is still required: put the same address there; it only has to be set, the app needs no domain. It works only at
home, and the web app does not work this way: for the browser use A or B. Only on a home or office network behind a
router: on a rented server the "LAN address" is a public one, and this would put the login and your health data on the
internet without encryption. There, use A or B.

## Day to day

| | |
|---|---|
| Update | read the release in `CHANGELOG.md`, then `docker compose --env-file backend.env pull && docker compose --env-file backend.env up -d` (or let a watcher such as Dockwatch or Watchtower follow `:latest`) |
| Status | `docker compose --env-file backend.env ps` |
| Logs | `docker logs -f garmincoach-server-backend-1` (or `-frontend-1`) |
| Forgotten admin password | set `OPENCOACH_AUTH_RESET=true` in `backend.env`, run `up -d`, log in with the password in that file, then remove the line and run `up -d` again (this also turns off that account's second step) |
| Another user's forgotten password | an admin: *Instellingen › Gebruikers* › new initial password (they choose their own at next login) |
| Lost phone | log in on the web, then *Instellingen* › *Account* › *Apparaten* and log the phone out. With a second step on: log in with a recovery code, or let an admin turn it off at *Gebruikers*. No codes and no other admin: the row "Forgotten admin password"; your password is then the one in `backend.env` |
| An older app or browser page that does not ask for the code of the second step | type the 6 digits directly after the password, or update it |
| Keep less history | everyone chooses for themselves: *Instellingen* › *Gegevens* › *Hoe lang bewaren*. Without a choice everything stays. The older part is deleted every night at 03:50 (server time zone); backups still hold it |

Never run `docker compose ... down -v`: that deletes your data volumes.

**Old environment names.** Installs from before OpenCoach used `GARMINCOACH_*` names in `backend.env`. They keep
working; the backend logs one line at start naming them (`Old environment names in use: …`). Rename them to
`OPENCOACH_*` whenever you like; when both are set, the `OPENCOACH_*` value wins.
One exception: a log level set as `LOGGING_LEVEL_DEV_GARMINCOACH` is ignored now; call it `LOGGING_LEVEL_DEV_OPENCOACH`.

## What the server keeps of Garmin's data

Every night at 03:45 (server time zone) the server clears what it no longer needs. **This is final**: a cleared value is not
fetched again, and only a backup made before still holds it. The numbers in the app stay: they are stored as their own values,
and only Garmin's untouched copy (`raw`) and the FIT files go; what does change is the route (see "Routes and locations" below).
Three settings in `backend.env`; `0` means keep for ever, and all three at `0` turn these three off (the route rules below are
no setting and run every night):

| Setting | Default | What goes |
|---|---|---|
| `OPENCOACH_RETENTION_RAW_DAYS` | `90` | Garmin's raw JSON of a day (or workout) older than this; the row and its numbers stay. 1 to 29 counts as 30 (one WARN at start) |
| `OPENCOACH_RETENTION_FIT_FILE_DAYS` | `1` | a workout's FIT file this many days after it was saved, once its route and strength set are decoded (it is not fetched again) |
| `OPENCOACH_RETENTION_FAILED_FIT_FILE_DAYS` | `30` | the same for a file that a decoder failed on |

**Routes and locations (also final).** Garmin's start and end coordinates are taken out of every stored workout JSON, for
everyone, and out of the rows that still have them (the app never read them). **Garmin's own workout name is not changed**: it
can still hold a place name ("Utrecht Hardlopen"), and it stays in the database, in the app and in the export. A stored route
keeps only the points that are at least 200 m from where the workout began and from where it ended, both along the route and in a
straight line, once: a workout that stays within 200 m of that spot in a straight line, or is shorter than about 400 m, keeps no route,
and a loop that passes the start halfway has a gap there. It hides the area around where a workout began and ended, not every place a
route passes: a route that starts and ends elsewhere but passes or stops at home still shows it, and a position that drifts slowly
from an indoor start can leave points closer than 200 m. A stored route that was stored whole is cut from its FIT file while the
server still has it (the full track, so a wrong first GPS fix is found), before any file is deleted; at most 200 files per person per
night are decoded for this, so with a long history the first clean-up takes several nights, and until a route is cut its file stays
(also when `OPENCOACH_RETENTION_FIT_FILE_DAYS` is `1`). Without a file the stored points are cut, the first two and the last two
counting as the start and end. **The clearing of FIT files and this cut belong together: update straight to a release that has both**,
because a server that only clears the files has deleted what the cut needs. A person chooses in the app whether the server keeps their routes at all (default off; everyone who exists when
you update keeps theirs on): turning them off deletes every stored point of that person, and their FIT files go the next night
whatever the route status is, also when `OPENCOACH_RETENTION_FIT_FILE_DAYS` is `0`. With routes on, a FIT file that the server
still has (one day by default, for ever at `0`) and the person's export hold the whole track, including the start.

A stack that is only a demo or a trial can start with routes on for the first user: `OPENCOACH_ROUTES_BOOTSTRAPUSERON=true` (the
synthetic stub stack sets it, and demo mode implies it). Leave it off on a real install.

`OPENCOACH_RETENTION_GARMIN_CRON` (default `0 45 3 * * *`) sets the time. Your own export (*Instellingen* › *Gegevens*) holds a
FIT file only while the server still has it.

**Before you update, and the backup.** Make a backup, and **copy that one backup somewhere else**: `backup.sh now --keep 14`
deletes it after 14 nights, and with it the only copy of the old raw data. If you ever restore a backup from before the update,
set the three settings to `0` first, or the next night clears the restored raw data and FIT files again. **That does not protect
the routes**: the route rules are no setting, so a restored backup loses the locations and the first and last 200 m of its routes
again the next night. Nothing switches that off, and the old routes are only in the backup, so an export taken before you restore cannot
hold them: restore, then take the export of the routes you want to keep **before 03:45 that night**.

**First nights and disk space.** The first clean-up of a server with a long history can take several nights (at most 20 000 rows per
person per night). PostgreSQL does not give the space back to the disk by itself: the files do not shrink, the freed space is
reused, and the next backup is smaller.

## Moving to the closed ports (installs from before 2026-12-17)

Updating the images does not change your `compose.yml`. With an older one, ports 30233 and 30234 answer on every network
address of the server, without HTTPS, also when ufw says they are closed. Take the new file once:
1. Look up where your proxy runs in the table under "Reverse proxy" and, if it says so, add `OPENCOACH_BIND` to
   `backend.env`. Without it a proxy in Docker or on another machine answers "502 Bad Gateway" after step 2. A script or
   updater of your own must pass `--env-file backend.env` too, or it does not see the line.
2. Keep your old file (`cp compose.yml compose.yml.bak`), put the new `deploy/compose.yml` in its place, carry over your
   own changes, and run `docker compose --env-file backend.env up -d`. Your data stays: the volumes keep their names.
3. Check: `docker compose --env-file backend.env ps` shows `127.0.0.1` or your own address before `:30233` and `:30234`,
   never `0.0.0.0`. Open your domain and log in.

Back to the old way: put `compose.yml.bak` back and run `up -d`.

## Encrypt the server's disk

The database on the disk is not encrypted by OpenCoach. Turn on disk encryption of the machine itself (LUKS on Linux, the
encrypted volume option of a NAS or hosting provider). Then a stolen, sold or returned disk is unreadable. It does not help
against someone who gets into the running server: there the disk is unlocked. Against that: install updates, use long
passwords, and keep the ports closed as above.

## Backups

A backup holds everyone's health data and the keys, so `backup.sh` always encrypts it. It stands
next to `compose.yml` (an older install: copy `deploy/backup.sh` from this repo into that folder) and needs only Docker.

**Once:**
```bash
chmod +x backup.sh
./backup.sh setup
```
This shows your **recovery key**, one time. Save it in a password manager or on paper, not on this server. Without it nobody
can open a backup, you neither; with it anybody can. (A key you made yourself with `age-keygen` on another machine:
`./backup.sh setup --recipient age1…`.)

**Every time, or from cron:**
```bash
./backup.sh now                # one file: backups/opencoach-<date>-<time>.age.tar
./backup.sh now --keep 14      # the same, and removes all but the 14 newest
# crontab -e, every night at 03:15:
# 15 3 * * * /home/you/opencoach/backup.sh now --keep 14 >/dev/null
```
Each backup notes its time in the database, so the admins' Veiligheid page can show how old the last one is. It only knows
that `backup.sh` made one, not whether the file is still there or the recovery key is kept.
With `>/dev/null` cron only reports what goes wrong, and only if this server can send mail: look now and then whether last
night's file is there.

Copy the files to another machine or a cloud drive: a backup on the server's own disk is lost with that disk. The server
itself cannot read them. Deleting a user does not remove them from older backups, so do not keep those for years.

**Restore**, on the same server or on a new one (do step 1 of "One-time setup" first, except `up -d`; there
`backend.env` may have other passwords):
```bash
./backup.sh restore backups/opencoach-<date>-<time>.age.tar
```
It asks for the recovery key, reads the whole backup before it changes anything, makes a backup of what is there now
(if you did the setup here), and then replaces all data on this server:
the database, the Garmin keys and `secrets.key`. Everyone logs in again with the accounts and passwords of the backup;
whoever was deleted after it is back. The second step at login is as it was then too: turned on after the backup, it is off
again. A recovery code used after the backup works again: make new ones (*Instellingen* ›
*Account* › *Tweede stap*). OpenCoach must run a version at least as new as the one that made the backup. Try a
restore once before you need it.

What is not in it: the other lines of `backend.env` and your own changes to `compose.yml`. Backups made the old way
(`opencoach-<date>.dump` and `garmin-key-<date>.tgz`) are not encrypted: make a new one, then delete them everywhere.

## Check an image (optional)

Every image under `ghcr.io/limitlessrange` carries a signed statement that GitHub built it from a commit of this repo. Someone who only gets hold
of the image registry cannot make one. With the [GitHub CLI](https://cli.github.com), logged in:
```bash
gh attestation verify oci://ghcr.io/limitlessrange/opencoach-backend:latest --repo limitlessrange/opencoach
gh attestation verify oci://ghcr.io/limitlessrange/opencoach-frontend:latest --repo limitlessrange/opencoach
```
An image from before this existed (2026-12-17) has no statement: "no attestations found". Before an image becomes `:latest` it
is also scanned: with a known high or critical vulnerability that has a fix, it does not become `:latest`. Its `:<sha>` tag stays
in the registry without a statement, so check a tag this way before you roll back to it.

Postgres is not ours and not in these checks. `pull` (see "Update") brings its security fixes too.

## Rolling back

In `backend.env`, set `BACKEND_TAG` and/or `FRONTEND_TAG` to the last good release (`0.1.0`), or to the full sha of the
last good published version (the package's page on GitHub lists them; not every commit on `main` has an image), then run
`docker compose --env-file backend.env up -d`. A watcher leaves a fixed tag alone until you remove the line again.

There is one limit: Flyway migrates the database on startup, and an older backend refuses to start on a schema that a
newer one has already migrated. If the bad version contained a new migration, wait for a fix instead.

## The app's rights in the database

You do not have to do anything for this. At every start the backend container first prepares the database in a short step of
its own, with the database's own password (`POSTGRES_PASSWORD`). Then the server starts without that password. It logs in as
`opencoach_login`, a role that may read and write rows and nothing else, with a password that is new at every start and
written to no file. So if a bug ever let someone slip SQL into the app, they could not drop tables, run commands on the database
server or change the migration history (ADR 0046 §1.4).

Two limits. Such SQL could still read another user's rows (ADR 0019 U19.6); against that every query is parameterised, which
a test enforces. And someone who already runs commands inside the backend's container can still find the database's password
there.

- **Check:** `docker logs garmincoach-server-backend-1 2>&1 | grep "app pool connects"` names `opencoach_login`, or your own role.
- **You set a role yourself before** (`OPENCOACH_DB_APP_USERNAME` and `_PASSWORD` in `backend.env`): it keeps working. You may
  remove both lines and run `up -d`.
- **Two installs in one Postgres:** give each its own `OPENCOACH_DB_APP_USERNAME` and `OPENCOACH_DB_APP_PASSWORD` (generate it with
  `openssl rand -hex 24`). Otherwise the start of one locks the other out. The name: lowercase letters, digits and `_`.
- **A Postgres of your own** instead of the one in `compose.yml`: the user in `SPRING_DATASOURCE_USERNAME` must be allowed to
  make roles (`CREATEROLE`), or the backend does not start.
- **If the backend does not start** and its log says the login role's membership is not exactly the app role: someone gave
  it extra rights by hand. The log names the grant. Removing the role is enough, the next start makes it again:
  `docker compose --env-file backend.env exec -T postgres psql -U garmincoach -d garmincoach -c 'DROP OWNED BY opencoach_login' -c 'DROP ROLE opencoach_login'`.

## Feedback as a GitHub issue (optional)

In the app and on the web, *Instellingen › Feedback geven* sends feedback as an issue with the label `feedback` to
your own GitHub repo, with the sender's username, the page and the app version. A screenshot stays on the server
(deleted after 30 days); the issue links to it and only an admin can open it. Until you set this up, the entry is
hidden.

*On GitHub:*
1. Avatar › *Settings* › *Developer settings* › *Personal access tokens* › *Fine-grained tokens* › *Generate new token*.
2. *Token name* `opencoach-feedback`; *Resource owner* you; *Expiration* a custom date one year out (put a reminder in
   your calendar).
3. *Repository access*: *Only select repositories* › the repo that should receive the issues.
4. *Permissions* › *Repository permissions* › *Issues*: *Read and write*. Leave everything else at *No access*
   (*Metadata: Read-only* is added by GitHub). Do **not** give *Contents*.
5. *Generate token* and copy it (it starts with `github_pat_`; GitHub shows it once).
6. In the repo: *Issues* › *Labels* › *New label* › `feedback` › *Create label*.

*On the server*, in the folder with `compose.yml` and `backend.env`:
```bash
grep -cE '(OPENCOACH|GARMINCOACH)_FEEDBACK' backend.env   # must print 0
printf '\nOPENCOACH_FEEDBACK_GITHUB_REPO=%s\n' 'your-name/your-repo' >> backend.env
read -rs GH && printf 'OPENCOACH_FEEDBACK_GITHUB_TOKEN=%s\n' "$GH" >> backend.env && unset GH
# paste the token, press Enter (nothing is shown, nothing lands in the shell history)
docker compose --env-file backend.env up -d
docker logs garmincoach-server-backend-1 2>&1 | grep "Feedback to GitHub"
```
The last line prints `Feedback to GitHub: on (your-name/your-repo)`. Then in the app: *Instellingen › Feedback geven*,
type "Test", add a screenshot, *Versturen*: an issue "Feedback: Test" with the label `feedback` appears; its link
shows the screenshot after login. Close the issue.

- **Token expired or revoked:** sending answers "Versturen lukte niet…" and the log says `Feedback to GitHub failed:
  status 401` followed by `Feedback to GitHub: check OPENCOACH_FEEDBACK_GITHUB_TOKEN …`. Make a new token (steps 1-5),
  replace the line in `backend.env`, `up -d`.
- **Off at start:** `Feedback to GitHub: off (…)` names the reason (no token, no or a bad repo name, or screenshots off
  because the public URL is not https).
- **Turn it off:** remove the token line, `up -d`.

## Moving your data from a local stack to the server

Only if you ran this repo's local stack on a Mac (`tools/run-local.sh`, README "Run it for yourself on this Mac") and
want to continue on the server. It replaces
everything in the server's database with the local data.

**On the local machine** (repo root):
```bash
tools/run-local.sh stop                       # nothing writes while you copy (Postgres keeps running)
docker compose exec -T postgres pg_dump -U garmincoach -Fc garmincoach > ~/opencoach-local.dump
scp ~/opencoach-local.dump <server>:~/opencoach/
```

**On the server** (in the folder with `compose.yml`):
```bash
# 1. The server must run a version at least as new as the local stack (an older backend refuses a newer schema).
docker compose --env-file backend.env pull && docker compose --env-file backend.env up -d
# 2. Stop the app, replace the database, start again.
docker compose --env-file backend.env stop backend frontend
docker compose --env-file backend.env exec -T postgres psql -U garmincoach -d postgres \
  -c 'DROP DATABASE garmincoach WITH (FORCE)' -c 'CREATE DATABASE garmincoach OWNER garmincoach'
docker compose --env-file backend.env exec -T postgres pg_restore -U garmincoach -d garmincoach --exit-on-error \
  < opencoach-local.dump
docker compose --env-file backend.env up -d
docker logs garmincoach-server-backend-1 2>&1 | grep -i owner
```
The local stack runs without login, so its data belongs to a user called `owner` without a password. On this first
start the server gives that user the admin name and password from `backend.env`, and the data stays with it (the log
says "Gave the owner the admin name and password from the environment"). Log in at `https://<PUBLIC_HOST>` with those.

**Then, in the app or on the web:**
- *Instellingen* › *Coach*: enter the model key again. Stored secrets (model key, Mealie token, calendar addresses) are
  encrypted with a key that belongs to each machine (`secrets.key`), so the local copies cannot be read on the server.
- *Instellingen* › *Garmin*: if it says there is no key, enter your Garmin key (the server keeps it in its own volume).
- iPhone/iPad: on the connect screen choose *Ander adres* (or *Instellingen* › server), enter `https://<PUBLIC_HOST>`
  and log in.

**Last:** run `tools/run-local.sh uninstall` on the local machine so it stops syncing on its own, and delete the dump
on both machines (it holds all your data).

## Updating automatically (optional)

The images are rebuilt at night when `main` changed and all tests pass. To follow them without logging in, let a container updater such
as Dockwatch or Watchtower pull `opencoach-backend` and `opencoach-frontend` on a schedule, or run
`docker compose --env-file backend.env pull && docker compose --env-file backend.env up -d` yourself. Your server
always pulls; nothing ever connects to it.
