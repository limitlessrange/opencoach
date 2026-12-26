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

## How the images are made

GitHub Actions builds them from this repo, with every action pinned to a commit and every base image to a digest. An image
with a known high or critical vulnerability that has a fix is not published. The backend and web images are scanned again every
night, and rebuilt when such a vulnerability turns up. Each image under `ghcr.io/limitlessrange` carries a signed statement of
the commit and workflow it came from: deploy/README.md "Check an image".

## In scope

- The `/api` Host/Origin/JSON filter against DNS rebinding and cross-site requests (ADR 0002 §6).
- Login, the second step, sessions, invites and per-user data isolation (ADRs 0018, 0019, 0049: row-level security).
- Handling of Garmin keys, model keys and other stored secrets (written once, never returned; see the next section for what
  is encrypted).
- Requests the server makes on a user's behalf: calendar feeds, Mealie, model endpoints, Open Food Facts (SSRF).

## What is encrypted on the server, and what is not

| Stored | How |
|---|---|
| Passwords | bcrypt hash |
| Login sessions | SHA-256 of the token, never the token |
| Recovery codes of the second step | SHA-256 of each random code, never the code |
| Model keys, Mealie tokens, calendar links, the push key, the secret of the second step | AES-256-GCM in the database; the key is `secrets.key` in the `garmin-key` volume, or `OPENCOACH_SECRETS_KEY` |
| Everything in `backend.env` (database passwords, first admin password, and a model key, feedback token or secrets key set there) | **Not encrypted**: keep the file at `chmod 600`, out of any repository, and out of unencrypted backups |
| Garmin keys | **Not encrypted**: a file in the `garmin-key` volume that only the app's user can read (0600) |
| Health data, food, journal, coach chats, routes | **Not encrypted** by OpenCoach: whoever has the database or a dump of it can read them |
| A backup made with `deploy/backup.sh` | Encrypted with [age](https://age-encryption.org) to a public key. Only the recovery key opens it, and that is never stored on the server |

So protect the server's disk and your backups (deploy/README.md "Encrypt the server's disk" and "Backups"). What we are
doing about it is in ADR 0046.

## Out of scope

- Problems that need an attacker who already has the server's shell, its `backend.env` or its database.
- Denial of service against a single self-hosted instance through sheer request volume.
- Findings in Garmin's own services: report those to Garmin.
