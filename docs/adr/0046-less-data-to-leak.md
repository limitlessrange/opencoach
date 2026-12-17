# ADR 0046: Less data to leak: safe defaults, short retention, encrypted backups

Status: accepted (owner, 2026-12-17: the four steps, their order and the periods in §2). Built: §1.1, §1.3, §1.7
(2026-12-17, `ServerComposeTest`) and §1.2 (`deploy/backup.sh`, `tools/backup-test.sh`), §1.6 (same day, for new images); the first four reach an existing install only
when its host takes the new `compose.yml` and `backup.sh`. Details
marked "lead" were filled in while writing and may be changed by the build's ruling; §7 lists what the owner still decides.

Amends ADR 0001 (raw JSON and FIT files are kept for good), ADR 0009 (routes are always stored) and ADR 0018 (§6 and §8:
both ports open on the own network, no variables; "Not doing (here)": no 2FA), each from the moment its step is built.

## Context
The owner (2026-12-17): we handle very personal data, leaks happen every day, and "ik voel me verantwoordelijk voor mensen
die dit zelf hosten en er niet goed mee omgaan". So the measure is not what a careful host can do, but what a careless host
gets without doing anything.

What each kind of loss gives away today (read from the code, 2026-12-17):

| What is lost | What is readable |
|---|---|
| A database dump or a copy of the volume | Health data, journal, sore spots, food, coach chats, GPS routes (often the home address). Not: passwords (bcrypt), sessions (hashed), links and model keys (AES-GCM) |
| The `garmin-key` volume as well | Also the Garmin keys (plain text, 0600) and `secrets.key`, which opens every stored link |
| `backend.env` | The database passwords, the first admin password, and every model key, feedback token or secrets key set there (plain text) |
| The running backend | Everything of every user; its environment also holds the database owner's password |
| One account | That person's data; a password is the only factor |
| Our images or CI | Every host that follows `:latest` |

What makes it worse than it has to be:
- `deploy/compose.yml` publishes 30233 and 30234 on every network address, over plain HTTP. Docker's published ports
  bypass ufw, so a host can believe the firewall closes them.
- The backup recipe in `deploy/README.md` writes the data and the keys unencrypted, next to each other.
- No health data is ever removed: raw JSON, the FIT file and the route points stay next to the parsed columns.
- People cannot export their data or delete their own account.
- `SECURITY.md` says Garmin keys are encrypted at rest. They are not.

## Decision

### 1. Safe without thinking (before "live")
"Live" (ADR 0044) does not happen before this step is done. The beta does not wait for it.

1. **Ports.** Both published ports bind to `127.0.0.1` unless the host sets another address: `OPENCOACH_BIND` (web) and
   `OPENCOACH_BACKEND_BIND` (backend) (names: lead). `deploy/README.md` says which value a proxy in Docker or a LAN client
   needs. This breaks installs whose proxy reaches the port through another address, so it ships in a release whose notes
   start with it.
2. **Backups.** One backup and one restore command. A backup is one file with the database, the key volume and
   `OPENCOACH_SECRETS_KEY` when set, always encrypted; there is no unencrypted option. It encrypts to a public key; the
   recovery key is shown once at setup and is never stored on the server. Plain data never touches the disk on the way. Lose
   the recovery key and the backups are worthless: the setup says so. Existing tooling (`age`), no crypto of our own. The
   unencrypted recipe leaves the README. Build (lead): the host runs `deploy/backup.sh`, so the app needs no access to the
   dump or to Docker; a restore checks the whole file before it changes anything, first backs up what is there, refuses a
   backup of a newer OpenCoach, ends every session, and needs no password of the old server.
3. **Containers.** Backend and frontend get `read_only` with a tmpfs for `/tmp`, `cap_drop: ALL` and `no-new-privileges`.
   Postgres is on a network only the backend shares.
4. **Database rights.** The app's own login role (ADR 0019 U19.1) becomes the default, not an option. The owner's password
   leaves the running backend's environment, so migrations run in a separate short-lived step. How an existing install gets
   there without hand work is ruled before the build.
5. **A "Veiligheid" page for admins**, web and app: the state of each item the server can know (login role, address over
   https, age of the last encrypted backup, admins without a second factor, server version) and what to do about it. It
   names no secrets and does not claim what it cannot see, such as disk encryption.
6. **The way to the hosts.** Actions pinned to a commit SHA, base images to a digest, Dependabot alerts and updates on, an
   image scan in the nightly gate, build provenance attestations on every published image, and two-factor login required in
   the GitHub organisation. The README shows how to verify an image. Build (lead):
   - `tools/public-check.sh` refuses an action without a commit or a base image without a digest.
   - A pinned base image gets old, and the newest one is already behind on its distribution's fixes (2026-12-17: fixable
     high or critical vulnerabilities in all four images). So the runtime stage also installs today's packages, and drops what
     it does not use (npm, pebble). The price: the same commit does not build the same image twice.
   - The scan (`tools/image-scan.sh`, grype by digest) fails on high or critical with a fix. An image is pushed as `:<sha>`,
     scanned, attested (public repo only: GitHub does not offer it for our private one), and only then `:latest`. At night a published image with such a vulnerability is rebuilt; what
     a rebuild does not solve stays red until somebody does. The site is rebuilt and scanned weekly.
   - Dependabot's update pull requests are made in the private repo only, because the public one is written from it; weekly,
     and for versions at least a week old. Postgres in `deploy/compose.yml` keeps its tag: a host's file is never
     updated, so a digest there would stop its security fixes.
7. **Honest documents.** `SECURITY.md` says what is and is not encrypted. The README explains disk encryption: it helps
   against a stolen disk, not against someone on the running server.

### 2. Keep less
1. **FIT files** are deleted as soon as every decoder (heart rate, route, strength) is finished with them. A file whose
   decoding failed is kept for at most 30 days (lead). A deleted file is not fetched again.
2. **Raw Garmin JSON** is cleared after 90 days. The parsed columns stay. Three values are read from `raw` today and get
   their own storage, with a backfill, before anything is cleared: `sleepScoreFeedback`, `sleepScoreInsight`
   (`JdbcDashboardInputs`) and `heartRateValues` (`JdbcJournalQueries`). The build searches for others first. Whether the
   heart-rate series itself needs to be kept longer than 90 days is part of that ruling. Product and recipe data (Open Food
   Facts, Mealie) is not personal and is left alone.
3. **Routes are off for new users.** Someone who has not turned them on gets no stored points, and no coordinates in `raw`
   either, if Garmin's activity JSON turns out to hold them. Existing users keep their setting on.
4. **Start and end are cut off** every stored route, 200 m each (lead), also from the routes that are there already.
   Distance and time come from the activity and do not change. Limit: many routes from one door still point at a
   neighbourhood.
5. **A period per person** for their own history and, separately, coach chats. The default is "keep everything": comparing
   over years is what the product is for.
6. **Export and delete.** Everyone can download their own data (never a key or token) and delete their own account, both
   after entering the password again. Deleting covers what deleting by an admin covers today; the owner account stays
   protected (ADR 0019 U8). The page says that older backups still hold the data.

Clearing is final, also on existing installs. The release notes say so first, advise a backup, and name the setting that
turns the 90 days off (`0` = keep). The first clean-up runs after that release is installed, never as part of a migration.

### 3. Accounts
A second factor (TOTP with recovery codes, or passkeys: ruled at the build) and a list of signed-in devices that can be
ended one by one. Optional per person; the Veiligheid page shows admins without one.

### 4. Encrypt the most sensitive fields
Coach chats, free text and route points are sealed in the database with the server's key (`SecretCipher`). It protects a
leaked dump. It does not protect a server that is taken over, or a dump lost together with `secrets.key`. It comes last,
because §1.2 and §2 take away most of what it would protect; check then whether it is still worth its cost.

## Not chosen
- **Data the server itself cannot read** (a key derived from the password, or end to end). Sync, the coach, the daily note
  and push all compute on the server, also when nobody is signed in; those would mostly stop. A forgotten password would
  lose the history. Revisit only for old history that nothing computes on.
- **Encryption inside Postgres** (`pgcrypto`): the key passes through the database server, so it protects less than sealing
  in the app. Core Postgres 18 has no transparent encryption of its data files.
- **Only better documentation**: it reaches the careful host, not the one this ADR is about.

## Who is responsible
Not legal advice. As a rule the host is the controller (GDPR art. 4(7)), and a purely personal or household server falls
outside the GDPR (art. 2(2)(c)). The maker receives no data; recital 78 encourages makers to build in data protection. What
does rest with the project: safe defaults, and images people can trust.

## Consequences
- A new feature can no longer re-read years of raw JSON or FIT files. It starts from the last 90 days, or fetches again from
  Garmin where Garmin still has it (not verified). This is the price of §2, accepted by the owner.
- `CLAUDE.md` ("every Garmin record is stored as parsed columns + the untouched JSON") and
  `agent-os/standards/database/raw-plus-parsed.md` change in the commit that builds §2.2, not before.
- `PRIVACY.md` and the site's privacy page get the periods and the export when those are live.
- Tests that hold the promises: no port on another address by default (compose file), no plain data in a backup, nothing
  older than its period after a clean-up, no coordinates for a user with routes off, an export without secrets.
- The owner's server runs its own compose file in the homelab repo. §1.1 to §1.4 do not reach it by themselves, and its
  nightly updater makes its own `pg_dumpall`: both need a separate change there (BL-256).

## 7. Open, for the owner
1. May the clean-up (§2.1, §2.2) and the cut-off (§2.4) run on the existing data of existing installs? Written as yes.
2. 200 m, or more?
3. Who signs in with a second factor: optional for all (as written), or required for admins?

## Sources
Read 2026-12-17: [Docker, packet filtering](https://docs.docker.com/engine/network/packet-filtering-firewalls/) ·
[PostgreSQL 18, encryption options](https://www.postgresql.org/docs/18/encryption-options.html) ·
[Home Assistant, encrypted backups](https://www.home-assistant.io/blog/2025/01/03/3-2-1-backup/) ·
[GitHub, artifact attestations](https://docs.github.com/en/actions/how-tos/secure-your-work/use-artifact-attestations/use-artifact-attestations) ·
GDPR [art. 2](https://gdpr-info.eu/art-2-gdpr/), [art. 4](https://gdpr-info.eu/art-4-gdpr/),
[recital 78](https://gdpr-info.eu/recitals/no-78/)
