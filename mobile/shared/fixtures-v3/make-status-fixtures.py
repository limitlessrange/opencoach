#!/usr/bin/env python3
"""Writes the ADR 0014 contract fixtures for the app (status-*.json, healing.json) into src/commonTest/fixtures.

Synthetic data only, shaped exactly as ADR 0014 §2/§3 and its stub scenarios (T1-T8) describe them; the mock story of
design v3 (zondag 22 november 2026). They stand in until the backend writes the real fixtures to
docs/adr/0014-fixtures/ (then those replace these). Run: python3 mobile/shared/fixtures-v3/make-status-fixtures.py
"""
import copy
import datetime as dt
import json
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "commonTest", "fixtures")
D = dt.date(2026, 11, 22)


def day(n):
    return (D + dt.timedelta(days=n)).isoformat()


def rng(key, status, low, high, source="SD28"):
    return {"key": key, "status": status, "low": low, "high": high, "source": source, "nightsNeeded": None}


LOADS = [0, 60, 0, 95, 0, 120, 0, 0, 70, 0, 110, 0, 85, 0, 40, 0, 130, 0, 0, 90, 0, 75, 0, 115, 0, 60, 0, 0,
         100, 0, 70, 0, 120, 0, 55, 0, 0, 95, 0, 130, 0, 80, 60, 0, 120, 0, 85, 0, 0, 110, 25, 0, 140, 0, 160, 0]
TYPES = {60: ["yoga"], 25: ["yoga"], 40: ["walking"], 55: ["walking"]}


def days56():
    out = []
    for i, load in enumerate(LOADS):
        date = day(i - 55)
        acute = sum(LOADS[max(0, i - 6): i + 1])
        chronic = sum(LOADS[max(0, i - 27): i + 1]) / 4.0
        types = [] if load == 0 else TYPES.get(load, ["basketball"] if load >= 110 else ["running"])
        out.append({"date": date, "load": float(load), "sessions": 0 if load == 0 else 1, "typeKeys": types,
                    "acute7d": float(acute), "chronic28dWeekly": round(chronic, 1)})
    return out


def hrv_reason():
    return {"code": "SIGN_WORSE", "effect": "LIMITS", "cap": "EASY", "metric": "HRV", "value": 46, "usual": 58.2, "delta": -12.2}


def hard_reason():
    return {"code": "HARD_YESTERDAY", "effect": "LIMITS", "cap": "EASY", "activityId": 123, "typeKey": "basketball",
            "aerobicTrainingEffect": 3.6, "anaerobicTrainingEffect": 2.1}


def readiness_reason(score=66, band="MODERATE"):
    return {"code": "READINESS", "effect": "SUPPORTS", "cap": None, "score": score, "band": band}


def calf(**over):
    s = {"part": "gastrocnemius-right", "kind": "STIFF", "severity": "MILD", "onsetSeverity": "MODERATE",
         "since": day(-3), "day": 4, "lastEntryDate": day(-1), "trend": "BETTER", "healingState": "ON_TRACK",
         "usual": {"low": 5, "median": 5, "high": 6, "episodes": 3}, "earlierEpisodes": 3, "answeredToday": False,
         "days": [{"date": day(-3), "severity": "MODERATE", "answer": None},
                  {"date": day(-2), "severity": "MODERATE", "answer": "SAME"},
                  {"date": day(-1), "severity": "MILD", "answer": "BETTER"},
                  {"date": day(0), "severity": None, "answer": None}],
         "flags": []}
    s.update(over)
    return s


def knee(**over):
    s = {"part": "knee-left", "kind": "SORE", "severity": "MILD", "onsetSeverity": "MILD", "since": day(-1), "day": 2,
         "lastEntryDate": day(-1), "trend": "BETTER", "healingState": "IMPROVING", "usual": None, "earlierEpisodes": 0,
         "answeredToday": False,
         "days": [{"date": day(-1), "severity": "MILD", "answer": "BETTER"}, {"date": day(0), "severity": None, "answer": None}],
         "flags": []}
    s.update(over)
    return s


def shoulder():
    return {"part": "side-deltoid-right", "kind": "PAIN", "severity": "MILD", "onsetSeverity": "MILD", "since": day(-5),
            "day": 6, "lastEntryDate": day(-2), "trend": "SAME", "healingState": "UNCHANGED", "usual": None,
            "earlierEpisodes": 1, "answeredToday": False, "days": [], "flags": []}


def base():
    hrv7 = [58, 61, 57, 60, 59, 55, 46]
    rhr7 = [51, 50, 52, 51, 52, 53, 55]
    bb7 = [72, 70, 66, 74, 69, 64, 61]
    sleep7 = [(455, 460), (430, 455), (470, 465), (445, 460), (410, 465), (440, 470), (372, 450)]
    weeks = [{"end": day(-56 + 7 * k), "load": float(v), "sessions": s} for k, (v, s) in
             enumerate([(430, 3), (455, 4), (400, 3), (470, 4), (520, 4), (480, 4), (450, 3), (492, 4), (540, 4)])]
    return {
        "date": D.isoformat(),
        "now": "2026-11-22T06:12:00Z",
        "lastSyncedAt": "2026-11-22T06:12:00Z",
        "phase": "MORNING",
        "night": {"status": "IN", "expectedAround": "07:30", "expectedBasis": 9},
        "yesterday": {"stressAvg": 31, "stressLevel": "LOW", "bodyBatteryEnd": 28, "bodyBatteryEndAt": "2026-11-21T21:40:00Z"},
        "learning": {"active": False, "day": 412, "fullAt": 28},
        "verdict": {
            "call": {"status": "OK", "level": "EASY",
                     "reasons": [hrv_reason(), hard_reason(), readiness_reason()],
                     "signs": [{"metric": "HRV", "verdict": "WORSE", "value": 46, "usual": 58.2, "delta": -12.2},
                               {"metric": "RESTING_HR", "verdict": "IN_LINE", "value": 55, "usual": 51.4, "delta": 3.6}]},
            "baseLevel": "NORMAL", "step": 2,
            "readiness": {"status": "OK", "score": 66, "band": "MODERATE"},
            "provisional": False,
            "lead": {"domain": "RECOVERY", "state": "IN_PROGRESS", "part": None,
                     "session": {"activityId": 123, "typeKey": "basketball", "date": day(-1)}},
            "because": [hrv_reason(), hard_reason()],
            "checkin": {"done": False, "energy": None, "spotAnswers": []},
            "disagreement": None,
            "fits": {"ok": [{"typeKey": "yoga", "intensity": "LIGHT", "sessions56d": 7}],
                     "avoid": [{"typeKey": "basketball", "intensity": "HARD", "because": "PATTERN",
                                "part": "gastrocnemius-right", "kind": "STIFF"}]},
        },
        "performing": {
            "state": "BUILDING",
            "availability": {"status": "OK", "have": None, "need": None, "unit": None},
            "load7d": 540.0, "sessions7d": 4, "sessionsWithoutLoad7d": 1, "loadWeekAvg28d": 492.0,
            "normalWeek": {"low": 400.0, "median": 470.0, "high": 560.0, "weeks": 8},
            "weeks": weeks,
            "todaySessions": [],
            "days": days56(),
            "intensityMinutes7d": {"total": 95, "goal": 150},
            "fitness": {
                "vo2max": {"value": 47.2, "sport": "GENERIC", "asOf": day(-2), "change12w": 0.3, "direction": "STABLE",
                           "series": [{"date": day(-84 + 7 * k), "value": v} for k, v in
                                      enumerate([46.9, 47.0, 46.8, 47.1, 47.0, None, 47.2, 47.1, 46.9, 47.0, 47.1, 47.2, 47.2])]},
                "fitnessAge": {"value": 31.0, "chronologicalAge": 34, "achievable": 29.0, "asOf": day(-2), "change12w": 0.0},
            },
            "mix28d": {"labels": [{"label": "TEMPO", "sessions": 3}, {"label": "RECOVERY", "sessions": 4}], "unlabeled": 1},
        },
        "recovery": {
            "state": "IN_PROGRESS",
            "availability": {"status": "OK", "have": None, "need": None, "unit": None},
            "keyMetric": "HRV",
            "metrics": [
                {"metric": "HRV", "value": 46, "unit": "ms", "range": rng("HRV", "BELOW", 52, 71), "sign": "WORSE",
                 "off": True, "farOff": False, "last7": [{"date": day(i - 6), "value": v} for i, v in enumerate(hrv7)]},
                {"metric": "RESTING_HR", "value": 55, "unit": "bpm", "range": rng("RESTING_HR", "ABOVE", 49, 54), "sign": "IN_LINE",
                 "off": True, "farOff": False, "last7": [{"date": day(i - 6), "value": v} for i, v in enumerate(rhr7)]},
                {"metric": "BODY_BATTERY_AT_WAKE", "value": 61, "unit": "level", "range": rng("BODY_BATTERY", "IN_RANGE", 58, 84),
                 "sign": "IN_LINE", "off": False, "farOff": False, "last7": [{"date": day(i - 6), "value": v} for i, v in enumerate(bb7)]},
            ],
            "spots": [calf(), knee()],
        },
        "sleepStress": {
            "state": "SHORT",
            "availability": {"status": "OK", "have": None, "need": None, "unit": None},
            "night": {"sleepMinutes": 372, "needMinutes": 450, "percentOfNeed": 83, "awakeMinutes": 31, "score": 64,
                      "scoreRange": rng("SLEEP", "BELOW", 70, 86)},
            "last7": [{"date": day(i - 6), "sleepMinutes": s, "needMinutes": n} for i, (s, n) in enumerate(sleep7)],
            "debt7dMinutes": 220, "needTonightMinutes": 470, "usualWake": "07:05", "bedtimeAround": None,
            "stress": {"avgSoFar": 24, "level": "LOW", "observedAt": "2026-11-22T06:00:00Z", "usual": "IN_LINE", "n": 9},
            "bodyBattery": {"latest": 63, "at": "2026-11-22T06:00:00Z", "today": [{"ts": "2026-11-22T05:58:00Z", "level": 63}]},
        },
        "effectOfTheDay": {
            "card": {"id": "TIME_OF_DAY:yoga", "kind": "TIME_OF_DAY", "typeKey": "yoga", "status": "OK", "strength": "CLEAR",
                     "sampleSize": 9, "excludedOverlap": 0,
                     "headline": {"metric": "HRV", "delta": 5.4, "effectSd": 0.82, "valence": "BETTER"},
                     "recoveredBy": None,
                     "groups": [{"key": "EVENING", "sessionCount": 9, "effects": [{"metric": "HRV", "sampleSize": 9, "delta": 5.4, "effectSd": 0.82, "sameDirection": 8}]},
                                {"key": "MORNING", "sessionCount": 5, "effects": [{"metric": "HRV", "sampleSize": 5, "delta": 0.6, "effectSd": 0.1, "sameDirection": 3}]}],
                     "sessions": []},
            "points": [{"activityId": 500 + i, "startTimeLocal": day(-60 + 6 * i) + "T19:00:00", "morning": day(-59 + 6 * i),
                        "group": "EVENING", "delta": d, "z": round(d / 6.6, 2)}
                       for i, d in enumerate([7.4, 3.1, 9.0, 5.2, -1.2, 6.8, 4.4, 8.1, 5.8])],
        },
        "thenVsNow": [
            {"metric": "RESTING_HR", "unit": "bpm", "then": 54.0, "now": 52.0, "nThen": 7, "nNow": 7, "direction": "DOWN", "valence": "BETTER"},
            {"metric": "HRV", "unit": "ms", "then": 56.0, "now": 58.0, "nThen": 7, "nNow": 7, "direction": "STABLE", "valence": None},
            {"metric": "VO2_MAX", "unit": None, "then": 47.0, "now": 47.0, "nThen": 1, "nNow": 1, "direction": "STABLE", "valence": None},
            {"metric": "SLEEP_DURATION", "unit": "minutes", "then": 434.0, "now": 422.0, "nThen": 7, "nNow": 7, "direction": "STABLE", "valence": None},
            {"metric": "PAIN_DAYS", "unit": "days", "then": 9.0, "now": 6.0, "nThen": 28, "nNow": 28, "direction": "DOWN", "valence": "BETTER"},
        ],
        "weeks": [
            {"from": day(-55 + 7 * k), "to": day(-49 + 7 * k), "performingState": st, "recoveredMornings": r,
             "judgedMornings": 7, "shortNights": sn, "nights": 7}
            for k, (st, r, sn) in enumerate([("HOLDING", 6, 1), ("HOLDING", 7, 0), ("LOWER", 7, 2), ("BUILDING", 5, 0),
                                             ("LOWER", 7, 2), ("BUILDING", 5, 0), ("HOLDING", 6, 1), ("BUILDING", 3, 2)])
        ],
    }


def write(name, data):
    with open(os.path.join(OUT, name + ".json"), "w") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)


def main():
    s = base()
    # Default (ADR 0009 H7 shape + T4): EASY, short night, lead RECOVERY IN_PROGRESS from Saturday's basketball.
    s["weeks"][-1]["judgedMornings"] = 6
    write("status", s)

    # T1 good day: GO, everything in range, lead RECOVERY RECOVERED, sleep GOOD.
    g = copy.deepcopy(s)
    g["verdict"]["call"] = {"status": "OK", "level": "GO", "reasons": [{"code": "ALL_IN_LINE", "effect": "SUPPORTS"}, readiness_reason(82, "READY")], "signs": []}
    g["verdict"].update({"baseLevel": "GO", "step": 4, "readiness": {"status": "OK", "score": 82, "band": "READY"},
                         "lead": {"domain": "RECOVERY", "state": "RECOVERED", "part": None, "session": None}, "because": [],
                         "fits": {"ok": [{"typeKey": "basketball", "intensity": "HARD", "sessions56d": 9},
                                         {"typeKey": "yoga", "intensity": "LIGHT", "sessions56d": 7}], "avoid": []}})
    g["performing"]["state"] = "HOLDING"
    g["recovery"].update({"state": "RECOVERED", "spots": [knee(healingState="NEARLY_GONE")]})
    for m in g["recovery"]["metrics"]:
        m.update({"off": False, "sign": "IN_LINE"})
        m["range"]["status"] = "IN_RANGE"
    g["recovery"]["metrics"][0]["value"] = 62
    g["sleepStress"].update({"state": "GOOD"})
    g["sleepStress"]["night"].update({"sleepMinutes": 470, "needMinutes": 450, "percentOfNeed": 104, "score": 82})
    write("status-good", g)

    # T2 night not in yet (06:48): provisional, availability NOT_IN_YET, strip open.
    w = copy.deepcopy(s)
    w.update({"now": "2026-11-22T05:48:00Z", "lastSyncedAt": "2026-11-21T22:05:00Z", "night": {"status": "PENDING", "expectedAround": "07:30", "expectedBasis": 9}})
    w["verdict"].update({"provisional": True, "readiness": {"status": "INSUFFICIENT_DATA", "score": None, "band": None},
                         "lead": {"domain": "NIGHT_PENDING", "state": None, "part": None, "session": None},
                         "because": [hard_reason(), {"code": "COMPLAINT", "effect": "LIMITS", "cap": "EASY", "part": "gastrocnemius-right",
                                                     "kind": "STIFF", "severity": "MILD", "since": day(-3), "trend": "BETTER"}],
                         "baseLevel": None})
    w["verdict"]["call"] = {"status": "OK", "level": "EASY", "reasons": [hard_reason()], "signs": []}
    w["recovery"].update({"state": None, "availability": {"status": "NOT_IN_YET", "have": None, "need": None, "unit": None}})
    for m in w["recovery"]["metrics"]:
        m["value"] = None
        m["last7"][-1]["value"] = None
    w["sleepStress"].update({"state": None, "night": None, "availability": {"status": "NOT_IN_YET", "have": None, "need": None, "unit": None}})
    w["sleepStress"]["last7"][-1].update({"sleepMinutes": None})
    write("status-wait", w)

    # Night missing (after 12:00): same layout, NO_DATA words.
    mi = copy.deepcopy(w)
    mi.update({"now": "2026-11-22T12:30:00Z", "lastSyncedAt": "2026-11-22T12:30:00Z", "night": {"status": "MISSING", "expectedAround": "07:30", "expectedBasis": 9}})
    mi["verdict"].update({"provisional": True, "lead": {"domain": "RECOVERY", "state": None, "part": None, "session": None}, "because": [hard_reason()]})
    mi["recovery"]["availability"]["status"] = "NO_DATA"
    mi["sleepStress"]["availability"]["status"] = "NO_DATA"
    write("status-missing", mi)

    # T3 warming up: learning day 5, recovery 5/14, performing 5/28, sleep from Garmin's need.
    n = copy.deepcopy(s)
    n.update({"learning": {"active": True, "day": 5, "fullAt": 28}})
    n["verdict"]["call"] = {"status": "INSUFFICIENT_DATA", "level": None, "reasons": [], "signs": []}
    n["verdict"].update({"baseLevel": None, "step": None, "readiness": {"status": "INSUFFICIENT_DATA", "score": None, "band": None},
                         "lead": {"domain": "LEARNING", "state": None, "part": None, "session": None}, "because": [],
                         "fits": {"ok": [], "avoid": []}, "disagreement": None})
    n["performing"].update({"state": None, "availability": {"status": "LEARNING", "have": 5, "need": 28, "unit": "DAYS"},
                            "normalWeek": None, "sessions7d": 2, "sessionsWithoutLoad7d": 0, "weeks": n["performing"]["weeks"][-1:],
                            "days": [dict(d, load=0.0, sessions=0, typeKeys=[]) for d in n["performing"]["days"][:-5]] +
                                    [{"date": day(i - 4), "load": l, "sessions": 1 if l else 0, "typeKeys": t, "acute7d": None, "chronic28dWeekly": None}
                                     for i, (l, t) in enumerate([(0.0, []), (130.0, ["basketball"]), (0.0, []), (40.0, ["yoga"]), (0.0, [])])],
                            "fitness": {"vo2max": None, "fitnessAge": None}})
    n["recovery"].update({"state": None, "availability": {"status": "LEARNING", "have": 5, "need": 14, "unit": "NIGHTS"},
                          "keyMetric": None, "spots": []})
    n["recovery"]["metrics"][0].update({"value": 49, "range": {"key": "HRV", "status": "WARMING_UP", "low": None, "high": None, "source": None, "nightsNeeded": 9}})
    for m in n["recovery"]["metrics"]:
        m["last7"] = [dict(x, value=None) if i < 2 else x for i, x in enumerate(m["last7"])]
        m["off"] = False
    n["recovery"]["metrics"][0]["last7"][-1]["value"] = 49
    n["sleepStress"].update({"state": "GOOD"})
    n["sleepStress"]["night"].update({"sleepMinutes": 445, "needMinutes": 450, "percentOfNeed": 99, "score": 78})
    n["effectOfTheDay"] = None
    write("status-new", n)

    # T5 evening (21:40): bedtime, Body Battery through the day, a light yoga session, the strip answered.
    e = copy.deepcopy(s)
    e.update({"now": "2026-11-22T20:40:00Z", "lastSyncedAt": "2026-11-22T20:38:00Z", "phase": "EVENING"})
    e["verdict"]["checkin"] = {"done": True, "energy": 3, "spotAnswers": [{"part": "gastrocnemius-right", "answer": "SAME"}]}
    e["verdict"]["disagreement"] = "NONE"
    for sp in e["recovery"]["spots"]:
        sp["answeredToday"] = True
    e["performing"].update({"sessions7d": 5, "todaySessions": [{"activityId": 321, "typeKey": "yoga", "start": "2026-11-22T09:40:00Z",
                                                                "end": "2026-11-22T10:25:00Z", "durationMinutes": 45, "load": 22.0,
                                                                "intensity": "LIGHT", "label": "RECOVERY"}]})
    e["sleepStress"].update({"bedtimeAround": "22:45", "stress": {"avgSoFar": 29, "level": "LOW", "observedAt": "2026-11-22T20:00:00Z", "usual": "IN_LINE", "n": 9},
                             "bodyBattery": {"latest": 31, "at": "2026-11-22T20:30:00Z",
                                             "today": [{"ts": "2026-11-22T06:00:00Z", "level": 61}, {"ts": "2026-11-22T09:30:00Z", "level": 55},
                                                       {"ts": "2026-11-22T11:00:00Z", "level": 52}, {"ts": "2026-11-22T14:00:00Z", "level": 45},
                                                       {"ts": "2026-11-22T17:00:00Z", "level": 38}, {"ts": "2026-11-22T20:30:00Z", "level": 31}]}})
    write("status-evening", e)

    # T6 after a session (14:30): Saturday still leads, a light yoga session today.
    a = copy.deepcopy(s)
    a.update({"now": "2026-11-22T13:30:00Z", "lastSyncedAt": "2026-11-22T13:28:00Z", "phase": "AFTER_SESSION"})
    a["performing"].update({"sessions7d": 5, "todaySessions": e["performing"]["todaySessions"]})
    write("status-after", a)

    # Rest day: REST, recovery BEHIND (all three off).
    r = copy.deepcopy(s)
    r["verdict"]["call"]["level"] = "REST"
    r["verdict"].update({"step": 1, "readiness": {"status": "OK", "score": 41, "band": "TAKE_IT_EASY"}, "baseLevel": "EASY",
                         "lead": {"domain": "RECOVERY", "state": "BEHIND", "part": None, "session": None},
                         "because": [hrv_reason(), {"code": "SIGN_WORSE", "effect": "LIMITS", "cap": "REST", "metric": "RESTING_HR", "value": 58, "usual": 51}],
                         "fits": {"ok": [], "avoid": [{"typeKey": "basketball", "intensity": "HARD", "because": "LEVEL", "part": None, "kind": None}]}})
    r["recovery"]["state"] = "BEHIND"
    r["recovery"]["metrics"][0]["value"] = 41
    r["recovery"]["metrics"][1].update({"value": 58, "off": True})
    r["recovery"]["metrics"][2].update({"value": 34, "off": True})
    r["recovery"]["metrics"][2]["range"]["status"] = "BELOW"
    write("status-rest", r)

    # T7 no training in 28 days.
    nt = copy.deepcopy(s)
    nt["performing"].update({"state": "NO_TRAINING", "sessions7d": 0, "load7d": 0.0, "sessionsWithoutLoad7d": 0, "todaySessions": [],
                             "weeks": [dict(x, load=0.0, sessions=0) for x in nt["performing"]["weeks"]],
                             "days": [dict(d, load=0.0, sessions=0, typeKeys=[], acute7d=0.0, chronic28dWeekly=0.0) for d in nt["performing"]["days"]]})
    nt["verdict"].update({"fits": {"ok": [], "avoid": []}, "lead": {"domain": "SLEEP_STRESS", "state": "SHORT", "part": None, "session": None},
                          "because": [hrv_reason()]})
    nt["effectOfTheDay"] = None
    write("status-notraining", nt)

    # T8 feel higher: energy 5 under the EASY call.
    fh = copy.deepcopy(s)
    fh["verdict"].update({"checkin": {"done": True, "energy": 4, "spotAnswers": []}, "disagreement": "FEEL_HIGHER", "because": [hrv_reason()]})
    write("status-feel-higher", fh)

    # T8 feel lower: energy 1, ENERGY_LOW lowers GO to NORMAL... here to EASY; FEEL leads.
    fl = copy.deepcopy(g)
    low = {"code": "ENERGY_LOW", "effect": "LIMITS", "cap": "EASY", "energy": 1}
    fl["verdict"]["call"] = {"status": "OK", "level": "EASY", "reasons": [low, readiness_reason(82, "READY")], "signs": []}
    fl["verdict"].update({"step": 2, "lead": {"domain": "FEEL", "state": "LOW", "part": None, "session": None}, "because": [low],
                          "checkin": {"done": True, "energy": 1, "spotAnswers": []}, "disagreement": "FEEL_LOWER",
                          "fits": {"ok": [{"typeKey": "yoga", "intensity": "LIGHT", "sessions56d": 7}],
                                   "avoid": [{"typeKey": "basketball", "intensity": "HARD", "because": "LEVEL", "part": None, "kind": None}]}})
    for x in fl["recovery"]["spots"]:
        x["answeredToday"] = True
    write("status-feel-lower", fl)

    # Three spots, lead BODY.
    sp = copy.deepcopy(s)
    sp["recovery"]["spots"] = [calf(), knee(), shoulder()]
    sp["verdict"].update({"lead": {"domain": "BODY", "state": "ON_TRACK", "part": "gastrocnemius-right", "session": None},
                          "because": [{"code": "COMPLAINT", "effect": "LIMITS", "cap": "EASY", "part": "gastrocnemius-right",
                                       "kind": "STIFF", "severity": "MILD", "since": day(-3), "trend": "BETTER"}, hrv_reason()]})
    write("status-spots", sp)

    healing = {
        "part": "gastrocnemius-right",
        "open": calf(),
        "reports": [
            {"date": day(-3), "kind": "STIFF", "severity": "MODERATE", "answer": None, "sessionsThatDay": []},
            {"date": day(-2), "kind": "STIFF", "severity": "MODERATE", "answer": "SAME", "sessionsThatDay": []},
            {"date": day(-1), "kind": "STIFF", "severity": "MILD", "answer": "BETTER",
             "sessionsThatDay": [{"activityId": 123, "typeKey": "basketball", "name": None}]},
        ],
        "past": [{"since": "2026-10-14", "until": "2026-10-18", "days": 5, "kind": "STIFF", "closedBy": "GONE"},
                 {"since": "2026-09-09", "until": "2026-09-14", "days": 6, "kind": "STIFF", "closedBy": "GONE"},
                 {"since": "2026-08-12", "until": "2026-08-16", "days": 5, "kind": "STIFF", "closedBy": "GONE"}],
        "usual": {"low": 5, "median": 5, "high": 6, "episodes": 3},
        "patterns": {"part": "gastrocnemius-right", "open": True, "observations": 9,
                     "headline": {"worse": "basketball", "better": "yoga"},
                     "patterns": [{"typeKey": "yoga", "status": "OK", "direction": "BETTER", "n": 5, "worse": 0, "same": 1, "better": 4},
                                  {"typeKey": "basketball", "status": "OK", "direction": "WORSE", "n": 4, "worse": 3, "same": 1, "better": 0}]},
    }
    write("healing", healing)
    write("healing-none", {"part": "knee-left", "open": None, "reports": [], "past": [], "usual": None, "patterns": None})


if __name__ == "__main__":
    main()
