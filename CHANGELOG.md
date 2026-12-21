# Changelog

What changed in each release of OpenCoach, and what a server needs. One version for the server images, the web and the
app (`MAJOR.MINOR.PATCH`; beta is `0.x`). A MINOR release may need a server update first; a PATCH never does. The images:
`:X.Y.Z` and `:X.Y` for a release, `:latest` for the newest release, `:edge` for everything on main between releases.

## 0.1.0

The first release. Before it, `:latest` followed every change on main. From now on it is the newest release; whoever
wants every change takes `:edge` (`BACKEND_TAG=edge` and `FRONTEND_TAG=edge` in `backend.env`).

**Take the new `compose.yml` and `backup.sh`** (deploy/README.md). An image update alone does not bring them:
- Both ports listen on this machine only (`127.0.0.1`). Docker's published ports go past a firewall such as ufw, so the
  address is the only lock. A proxy in Docker or on another machine needs `OPENCOACH_BIND`, the app on your own network
  `OPENCOACH_BACKEND_BIND` and `EXTRA_HOST` (deploy/README.md "Three ways to reach your server").
- Backend and frontend run read-only, without extra rights, and the running server no longer has the database owner's
  password (the container's settings still hold it, for the short step at the next start).
- `backup.sh` makes one encrypted file with the database and the keys, and restores it on an empty server.

**New since the public start (2026-12-11):**
- A "Veiligheid" page for admins, on the web and in the app: what the server knows of its own safety.
- The app checks that your server is new enough and says so when it is not.
- Saved meals, what you ate next to what you burned, vitamins and minerals, how processed your food is (NOVA), and the
  coach's cost per month.
- Check-in: sore spots stay on screen after an answer, one row answers all of them from three spots on.
- A demo server with made-up data, a privacy policy, and the site opencoach.nl.
- Images are scanned for known vulnerabilities before they are published, with a signed record of where they were built.
