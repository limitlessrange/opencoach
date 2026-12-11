#!/usr/bin/env python3
"""Build the curated exercise library for GarminCoach (ADR 0016 section 1).

Run: python3 -I tools/library/import.py [--cache DIR]

Reads tools/library/curation.json (selection, role, gentle, rank, garmin, avoidParts, instructions.nl) and
docs/adr/0016-mappings.json (valid part ids for avoidParts), downloads the pinned
upstream (yuhonas/free-exercise-db, Unlicense) and writes:
  docs/adr/0016-exercise-set.json
  backend/app/src/main/resources/library/exercise-set.json   (identical copy)
  backend/app/src/main/resources/library/photos/<id>/<n>.jpg (sips -Z 480, quality 70; macOS only)
Network is used only here. Downloads go to the cache dir (default: system temp), never into the repo.
Stdlib only. Idempotent: a re-run reproduces identical output.
"""
import argparse
import collections
import json
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request

SHA = "f00c92c7dcf1216a928a52c3706c7ce8e2f71ed5"  # upstream commit (main at 2026-11-23); do not float
RAW = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/" + SHA
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
CURATION = os.path.join(ROOT, "tools", "library", "curation.json")
MAPPINGS = os.path.join(ROOT, "docs", "adr", "0016-mappings.json")
SET_DOC = os.path.join(ROOT, "docs", "adr", "0016-exercise-set.json")
RES = os.path.join(ROOT, "backend", "app", "src", "main", "resources", "library")
SET_COPY = os.path.join(RES, "exercise-set.json")
PHOTOS = os.path.join(RES, "photos")
ROLES = ("STRETCH", "MOBILITY", "STRENGTH", "PLYOMETRIC")  # PLYOMETRIC: ADR 0026 section 2
VERBATIM = ("name", "level", "equipment", "force", "mechanic", "primaryMuscles", "secondaryMuscles")


def fetch(url, dest):
    if os.path.exists(dest) and os.path.getsize(dest) > 0:
        return
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    tmp = dest + ".part"
    with urllib.request.urlopen(url, timeout=60) as resp, open(tmp, "wb") as out:
        shutil.copyfileobj(resp, out)
    os.replace(tmp, dest)


def die(msg):
    sys.exit("import.py: " + msg)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cache", default=os.path.join(tempfile.gettempdir(), "garmincoach-library-" + SHA[:8]))
    args = ap.parse_args()
    cache = os.path.abspath(args.cache)
    if cache.startswith(ROOT + os.sep):
        die("cache dir must be outside the repository")

    with open(CURATION, encoding="utf-8") as f:
        curation = json.load(f)["exercises"]
    with open(MAPPINGS, encoding="utf-8") as f:
        parts = set(json.load(f)["partMuscles"])
    fetch(RAW + "/dist/exercises.json", os.path.join(cache, "exercises.json"))
    with open(os.path.join(cache, "exercises.json"), encoding="utf-8") as f:
        upstream = {e["id"]: e for e in json.load(f)}

    seen = set()
    for c in curation:
        if c["id"] in seen:
            die("duplicate id " + c["id"])
        seen.add(c["id"])
        if c["id"] not in upstream:
            die("id not upstream at pinned commit: " + c["id"])
        if c["role"] not in ROLES:
            die("bad role for " + c["id"])
        if not isinstance(c["gentle"], bool) or not isinstance(c["rank"], int):
            die("bad gentle/rank for " + c["id"])
        avoid = c.get("avoidParts", [])
        if not isinstance(avoid, list) or len(set(avoid)) != len(avoid):
            die("avoidParts must be a list without duplicates for " + c["id"])
        unknown = [p for p in avoid if p not in parts]
        if unknown:
            die("avoidParts not ADR 0009 base ids (mappings partMuscles) for %s: %s" % (c["id"], unknown))
        up = upstream[c["id"]]
        if not up["images"] or not up["instructions"]:
            die("no photo or instructions upstream: " + c["id"])
        if len(c["nl"]) != len(up["instructions"]):
            die("nl step count differs from upstream for " + c["id"])

    groups = collections.defaultdict(list)
    for c in curation:
        groups[upstream[c["id"]]["primaryMuscles"][0]].append(c["rank"])
    for muscle, ranks in groups.items():
        if sorted(ranks) != list(range(1, len(ranks) + 1)):
            die("ranks for %s are not 1..%d: %s" % (muscle, len(ranks), sorted(ranks)))

    exercises = []
    for c in curation:
        up = upstream[c["id"]]
        item = {"id": c["id"], "name": up["name"], "role": c["role"], "gentle": c["gentle"], "rank": c["rank"]}
        for k in VERBATIM[1:]:
            item[k] = up[k]
        item["instructions"] = {"en": up["instructions"], "nl": c["nl"]}
        item["photos"] = len(up["images"])
        item["garmin"] = c["garmin"]
        item["avoidParts"] = c.get("avoidParts", [])
        exercises.append(item)

    doc = {
        "adr": "0016",
        "source": {
            "library": "free-exercise-db",
            "repo": "github.com/yuhonas/free-exercise-db",
            "commit": SHA,
            "licence": "Unlicense",
            "photos": "provenance not stated upstream; bundled for personal use (ADR 0016 §1)",
        },
        "exercises": exercises,
    }
    text = json.dumps(doc, indent=2, ensure_ascii=False) + "\n"
    for path in (SET_DOC, SET_COPY):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)

    # photos: drop folders of exercises no longer in the set, then re-encode the selected ones
    os.makedirs(PHOTOS, exist_ok=True)
    for name in os.listdir(PHOTOS):
        if name not in seen:
            shutil.rmtree(os.path.join(PHOTOS, name), ignore_errors=True)
    for e in exercises:
        out_dir = os.path.join(PHOTOS, e["id"])
        shutil.rmtree(out_dir, ignore_errors=True)
        os.makedirs(out_dir)
        for n, rel in enumerate(upstream[e["id"]]["images"]):
            src = os.path.join(cache, "photos", e["id"], str(n) + ".jpg")
            fetch(RAW + "/exercises/" + rel, src)
            subprocess.run(
                ["sips", "-Z", "480", "-s", "format", "jpeg", "-s", "formatOptions", "70", src,
                 "--out", os.path.join(out_dir, str(n) + ".jpg")],
                check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    # report
    counts = collections.defaultdict(lambda: dict.fromkeys(ROLES, 0))
    gentle = collections.defaultdict(int)
    for e in exercises:
        m = e["primaryMuscles"][0]
        counts[m][e["role"]] += 1
        gentle[m] += e["gentle"]
    print("commit %s, %d exercises" % (SHA, len(exercises)))
    print("%-12s %7s %8s %8s %10s %6s" % ("muscle", "STRETCH", "MOBILITY", "STRENGTH", "PLYOMETRIC", "gentle"))
    for m in sorted(counts):
        r = counts[m]
        print("%-12s %7d %8d %8d %10d %6d" % (m, r["STRETCH"], r["MOBILITY"], r["STRENGTH"], r["PLYOMETRIC"], gentle[m]))
    print("gentle total %d, garmin-mapped %d, with avoidParts %d" % (
        sum(e["gentle"] for e in exercises), sum(1 for e in exercises if e["garmin"]),
        sum(1 for e in exercises if e["avoidParts"])))
    size = sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(PHOTOS) for f in fs)
    print("photos %d files, %.2f MB" % (sum(e["photos"] for e in exercises), size / 1048576))


if __name__ == "__main__":
    main()
