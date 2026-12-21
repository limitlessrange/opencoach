# Exercise library import (ADR 0016 §1)

Builds the curated, bundled exercise set for the pain-aware coach from `yuhonas/free-exercise-db`, pinned to one
commit SHA in `import.py` (Unlicense; text and data are public domain).
**Photo provenance is not stated upstream**; the photos are bundled for this personal app only (risk accepted,
ADR 0016 §1). Revisit before any sharing or distribution.
`curation.json` holds every human decision (selection, role, gentle, rank, Garmin key, Dutch steps); the script
copies everything else verbatim from upstream, so the output is reproducible.
Re-run (macOS, needs `sips` and network, stdlib only):
`python3 -I tools/library/import.py --cache <dir outside the repo>` (default: system temp dir).
Writes `docs/adr/0016-exercise-set.json`, an identical `backend/app/src/main/resources/library/exercise-set.json` and
the 480 px photos under `.../library/photos/<id>/<n>.jpg`, and prints counts per muscle and role.
Roles: STRETCH, MOBILITY, STRENGTH and, since ADR 0026 §2, PLYOMETRIC (jumps, bounds, throws; only the workout
builder uses them, the pain-aware suggestions never pick one). The set is capped at 220 exercises and 15 MB of photos.
To change the set, edit `curation.json` only (ranks must be 1..n per first primary muscle, `nl` has the same
number of steps as upstream), re-run, and commit the outputs.
