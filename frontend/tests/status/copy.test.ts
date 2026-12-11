import { describe, expect, it } from "vitest";
import type { HealingState, Status } from "@/lib/api";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import {
  becauseLine,
  doneSummary,
  fitRows,
  healingWord,
  hm,
  performingLine,
  performingWord,
  plain,
  recoveryLine,
  recoveryWord,
  sentence1,
  sentence2,
  sleepLine,
  sleepWord,
  spokenVerdict,
  spotSentence,
  stair,
  verdictNote,
} from "@/lib/status";
import * as f from "../fixtures/status";

const nl = dictionaries.nl.status;
const en = dictionaries.en.status;
const NB = "\u00a0";
const n = (s: string) => s.replace(/\u00a0/g, " ");

describe("design v3 copy (system.md §9), Dutch first", () => {
  it("words every ADR 0014 state code with exactly one word, in both languages", () => {
    for (const t of [nl, en]) {
      expect(Object.keys(t.performing).sort()).toEqual(["BUILDING", "HOLDING", "LOWER", "MUCH_MORE", "NO_TRAINING"]);
      expect(Object.keys(t.recovery).sort()).toEqual(["BEHIND", "IN_PROGRESS", "RECOVERED"]);
      expect(Object.keys(t.sleep).sort()).toEqual(["BUSY", "GOOD", "NEARLY_ENOUGH", "RESTLESS", "SHORT"]);
      expect(Object.keys(t.healing).sort()).toEqual(["IMPROVING", "NEARLY_GONE", "NEW", "ON_TRACK", "SLOWER_THAN_USUAL", "UNCHANGED", "WORSE"]);
    }
    expect(nl.sleep).toEqual({ GOOD: "Goed geslapen", NEARLY_ENOUGH: "Bijna genoeg", SHORT: "Korte slaap", RESTLESS: "Onrustig", BUSY: "Druk geweest" });
    expect(nl.healing).toEqual({
      NEW: "Nieuw",
      IMPROVING: "Gaat beter",
      ON_TRACK: "Op schema",
      SLOWER_THAN_USUAL: "Trager dan normaal",
      NEARLY_GONE: "Bijna weg",
      UNCHANGED: "Nog hetzelfde",
      WORSE: "Slechter gemeld",
    });
    expect(nl.call).toEqual({ REST: "Rustdag", EASY: "Rustige dag", NORMAL: "Gewone dag", GO: "Goed om te gaan" });
    // One word per state: no word is reused across the sets (must-fix 2).
    const all = [...Object.values(nl.performing), ...Object.values(nl.recovery), ...Object.values(nl.sleep), ...Object.values(nl.call)];
    expect(new Set(all).size).toBe(all.length);
  });

  it("never uses a grade word, 'moet', an exclamation mark or 'Waarom ›' in the Dutch copy", () => {
    const strings = JSON.stringify(nl);
    const templates = JSON.stringify(nl, (_k, v) => (typeof v === "function" ? v.toString() : v));
    expect(strings).not.toMatch(/!/);
    expect(templates).not.toMatch(/\bmoet\b|Waarom ›|\bslecht\b|\buitstekend\b|\bzwak\b|blessurerisico|streak|gemist/i);
  });

  it("formats durations with no-break spaces", () => {
    expect(hm(nl, 372)).toBe(`6${NB}u${NB}12`);
    expect(hm(en, 78)).toBe(`1${NB}h${NB}18`);
    expect(hm(nl, 45)).toBe(`45${NB}min`);
    expect(hm(nl, null)).toBe("—");
  });
});

describe("verdict templates (§9.2) per served lead", () => {
  const nlS1 = (s: Status) => {
    setActiveLang("nl");
    return n(sentence1(nl, s));
  };

  it("RECOVERY IN_PROGRESS with a hard session names the day; the act follows the call", () => {
    expect(nlS1(f.morning)).toBe("Je lijf is nog bezig met zaterdag.");
    expect(sentence2(nl, f.morning)).toBe("Beweeg vandaag licht.");
    setActiveLang("en");
    expect(sentence1(en, f.morning)).toBe("Your body is still recovering from Saturday.");
    expect(sentence2(en, f.morning)).toBe("Move lightly today.");
  });

  it("ADR 0025 A19: the NORMAL act says 'as planned' only with a planned session; other levels ignore the flag", () => {
    const normal = { ...f.morning, verdict: { ...f.morning.verdict, call: { ...f.morning.verdict.call, level: "NORMAL" as const } } };
    expect(sentence2(nl, normal, true)).toBe("Train zoals gepland.");
    expect(sentence2(nl, normal, false)).toBe("Je kunt gewoon trainen.");
    expect(sentence2(en, normal, true)).toBe("Train as planned.");
    expect(sentence2(en, normal, false)).toBe("You can train as usual.");
    expect(sentence2(nl, f.morning, false)).toBe("Beweeg vandaag licht.");
    expect(sentence2(nl, f.goodDay, false)).toBe("Train vandaag gerust hard.");
  });

  it("RECOVERY without a session, BEHIND and RECOVERED", () => {
    const noSession = { ...f.morning, verdict: { ...f.morning.verdict, lead: { ...f.morning.verdict.lead, session: null } } };
    expect(nlS1(noSession)).toBe("Je lijf is nog bezig met herstellen.");
    expect(nlS1(f.restDay)).toBe("Je herstel loopt achter.");
    expect(sentence2(nl, f.restDay)).toBe("Rust is vandaag je training.");
    expect(nlS1(f.goodDay)).toBe("Je lijf is hersteld.");
    expect(sentence2(nl, f.goodDay)).toBe("Train vandaag gerust hard.");
  });

  it("SLEEP_STRESS, PERFORMING, BODY and FEEL leads use that domain's own word", () => {
    expect(nlS1(f.sleepLeads)).toBe("Je sliep kort.");
    expect(nlS1(f.performingLeads)).toBe("Je trainde veel meer dan normaal.");
    expect(nlS1(f.bodyLeads)).toMatch(/^Je rechter .*kuit is stijf, dag 4: op schema\.$/);
    expect(nlS1(f.feelLower)).toBe("Je voelt je leeg.");
    for (const state of ["NEARLY_ENOUGH", "RESTLESS", "BUSY"] as const) {
      const s = { ...f.sleepLeads, verdict: { ...f.sleepLeads.verdict, lead: { ...f.sleepLeads.verdict.lead, state } } };
      expect(nlS1(s)).toBe({ NEARLY_ENOUGH: "Je sliep bijna genoeg.", RESTLESS: "Je sliep onrustig.", BUSY: "Je had een drukke dag." }[state]);
    }
  });

  it("E38 (O3 fix B6): the BODY lead uses the verb forms of nog.lead.body.* on every basis: doet pijn, heeft spierpijn, is stijf", () => {
    const withKind = (kind: "PAIN" | "SORE" | "STIFF") => ({
      ...f.bodyLeads,
      recovery: { ...f.bodyLeads.recovery, spots: f.bodyLeads.recovery.spots.map((sp) => (sp.part === "gastrocnemius-right" ? { ...sp, kind } : sp)) },
    });
    expect(nlS1(withKind("PAIN"))).toMatch(/^Je rechter .*kuit doet pijn, dag 4: op schema\.$/);
    expect(nlS1(withKind("SORE"))).toMatch(/^Je rechter .*kuit heeft spierpijn, dag 4: op schema\.$/);
    expect(nlS1(withKind("STIFF"))).toMatch(/^Je rechter .*kuit is stijf, dag 4: op schema\.$/);
    expect(nlS1(withKind("PAIN"))).not.toMatch(/is pijn/);
    setActiveLang("en");
    expect(n(sentence1(en, withKind("PAIN")))).toMatch(/^Your right .*calf hurts, day 4: /);
    expect(n(sentence1(en, withKind("SORE")))).toMatch(/^Your right .*calf is sore, day 4: /);
  });

  it("night pending: 'nog niet binnen', start easy after the hard day, the expected arrival in bold", () => {
    setActiveLang("nl");
    expect(nlS1(f.nightPending)).toBe("Je slaap is nog niet binnen.");
    expect(sentence2(nl, f.nightPending)).toBe("Begin rustig: zaterdag was zwaar.");
    expect(becauseLine(nl, f.nightPending)).toEqual(["Je slaap komt hier meestal binnen rond ", { b: "07:30" }, "."]);
    expect(plain(becauseLine(nl, f.nightPendingNoTime))).not.toMatch(/\d\d:\d\d/);
    expect(stair(nl, f.nightPending)).toEqual({ step: 0, word: "Advies volgt", spoken: "Advies: Advies volgt" });
  });

  it("learning: we don't know your normal yet, do what feels good", () => {
    setActiveLang("nl");
    expect(nlS1(f.learning)).toBe("Je normaal is nog niet bekend.");
    expect(sentence2(nl, f.learning)).toBe("Doe vandaag wat goed voelt.");
    expect(stair(nl, f.learning).word).toBe("We leren je kennen");
  });

  it("NONE: within your normal, or the act alone on a rest day", () => {
    const none = { ...f.goodDay, verdict: { ...f.goodDay.verdict, lead: { domain: "NONE" as const, state: null, part: null, session: null } } };
    expect(nlS1(none)).toBe("Je cijfers liggen binnen je normaal.");
    const rest = { ...f.restDay, verdict: { ...f.restDay.verdict, lead: { domain: "NONE" as const, state: null, part: null, session: null } } };
    expect(nlS1(rest)).toBe("");
  });

  it("after a session and in the evening only the words change", () => {
    setActiveLang("nl");
    expect(nlS1(f.afterSession)).toBe("Je lijf is nog bezig met zaterdag.");
    expect(sentence2(nl, f.afterSession)).toBe("Je bewoog licht, zoals gevraagd. Rust nu verder.");
    expect(nlS1(f.evening)).toBe("Je hield het licht, zoals je lijf vroeg.");
    expect(sentence2(nl, f.evening)).toBe("Ga rond 22:45 slapen.");
    expect(plain(becauseLine(nl, f.evening))).toBe("Body Battery 31 (je energievoorraad, 0–100): je lijf is toe aan slaap.");
  });

  it("because: at most two movers with their marks, READINESS never named", () => {
    setActiveLang("nl");
    const rich = becauseLine(nl, f.morning);
    expect(plain(rich)).toBe("Vooral door HRV onder je normaal en zwaar basketbal zaterdag.");
    expect(rich).toContainEqual({ mark: "hrv" });
    expect(rich).toContainEqual({ mark: "load" });
    setActiveLang("en");
    expect(plain(becauseLine(en, f.morning))).toBe("Mostly because of HRV below your normal and hard basketball Saturday.");
    expect(becauseLine(en, f.goodDay)).toEqual([]);
  });

  it("feel vs data: a Note when the feeling is higher; the feeling leads when it lowered the call", () => {
    expect(verdictNote(nl, f.feelHigher)).toEqual({ lead: "Jij voelt je fris", text: ", je cijfers zeggen rustig aan. Allebei tellen: train gerust, maar niet voluit." });
    expect(plain(becauseLine(nl, f.feelLower))).toBe("Je cijfers zien er goed uit, maar je gevoel telt mee. Daarom een stap lager.");
    expect(verdictNote(nl, f.restDay)?.text).toBe("Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.");
    expect(verdictNote(nl, f.morning)).toBeNull();
  });

  it("the spoken sentence names the call, its step, both sentences and the three words (§11)", () => {
    setActiveLang("nl");
    expect(n(spokenVerdict(nl, f.morning))).toBe(
      "Rustige dag, stap 2 van 4. Je lijf is nog bezig met zaterdag. Beweeg vandaag licht. Presteren: Je bouwt op. Herstel: Nog bezig. Slaap en stress: Korte slaap.",
    );
  });
});

describe("Past / Liever niet (§9.2 Fits)", () => {
  it("names the user's own sports, a generic walk when ok is short, and the pattern with its part", () => {
    setActiveLang("nl");
    const rows = fitRows(nl, f.morning);
    expect(rows.map((r) => r.term)).toEqual(["Past", "Liever niet"]);
    expect(plain(rows[0].rich)).toBe("Yoga en een wandeling");
    expect(n(plain(rows[1].rich))).toMatch(/^Basketbal, zolang je rechter .*kuit stijf is$/);
  });

  it("LEVEL avoid, REST avoid, no ok row when ok is empty, nothing during learning", () => {
    setActiveLang("nl");
    expect(plain(fitRows(nl, f.feelLower)[1].rich)).toBe("Zware trainingen zoals basketbal");
    expect(fitRows(nl, f.restDay).map((r) => [r.term, plain(r.rich)])).toEqual([["Liever niet", "Trainen met belasting"]]);
    expect(fitRows(nl, f.learning)).toEqual([]);
  });

  it("W7 (E36): REST under a CHECKIN call keeps the spot's PATTERN rows first, then the rest line; a Garmin REST keeps one line", () => {
    setActiveLang("nl");
    const pattern = f.morning.verdict.fits.avoid.filter((a) => a.because === "PATTERN");
    expect(pattern.length).toBeGreaterThan(0);
    const restWith = (basis: string): Status => ({
      ...f.restDay,
      night: { ...f.restDay.night, status: "IN" },
      verdict: { ...f.restDay.verdict, call: { ...f.restDay.verdict.call, basis, level: "REST" }, fits: { ok: [], avoid: pattern } },
    } as Status);
    const checkin = fitRows(nl, restWith("CHECKIN"));
    expect(checkin.map((r) => r.term)).toEqual(["Liever niet"]);
    expect(n(plain(checkin[0].rich))).toMatch(/^Basketbal, zolang je rechter .*kuit stijf is; trainen met belasting$/);
    expect(fitRows(nl, restWith("GARMIN")).map((r) => plain(r.rich))).toEqual(["Trainen met belasting"]);
  });

  it("W8: an unknown body kind reads as STIFF in nl and en (never a TypeError)", () => {
    const unknown = "NUMB" as never;
    expect(nl.lead.bodyIs("je knie", unknown)).toBe(nl.lead.bodyIs("je knie", "STIFF"));
    expect(en.lead.bodyIs("your knee", unknown)).toBe(en.lead.bodyIs("your knee", "STIFF"));
    expect(nl.lead.bodyIs("je knie", null)).toBe(nl.lead.bodyIs("je knie", "STIFF"));
    expect(nl.lead.bodyIs("je knie", "PAIN")).not.toBe(nl.lead.bodyIs("je knie", "STIFF"));
  });

  it("pending shows 'Al bekend'; evening shows tonight's need and tomorrow", () => {
    setActiveLang("nl");
    expect(fitRows(nl, f.nightPending)[0].term).toBe("Al bekend");
    const ev = fitRows(nl, f.evening);
    expect(ev.map((r) => r.term)).toEqual(["Slaap", "Morgen"]);
    expect(n(plain(ev[0].rich))).toBe("Je horloge zegt: 7 u 50 nodig");
    expect(plain(ev[1].rich)).toBe("Je advies komt met je slaap, meestal rond 07:30");
  });
});

describe("answer words and lines (§9.3)", () => {
  it("morning: the three words and lines of the mock story", () => {
    setActiveLang("nl");
    expect(performingWord(nl, f.morning)).toEqual({ word: "Je bouwt op", mode: "word" });
    expect(plain(performingLine(nl, f.morning, false))).toBe("4 trainingen, iets meer dan je normale week. Je conditie blijft gelijk.");
    expect(recoveryWord(nl, f.morning)).toEqual({ word: "Nog bezig", mode: "word" });
    expect(n(plain(recoveryLine(nl, f.morning, true)))).toBe("HRV 46 ms (hoe soepel je hart varieert in je slaap): onder je normaal.");
    expect(n(plain(recoveryLine(nl, f.morning, false)))).toBe("HRV 46 ms: onder je normaal.");
    expect(sleepWord(nl, f.morning)).toEqual({ word: "Korte slaap", mode: "word" });
    expect(n(plain(sleepLine(nl, f.morning)))).toBe("6 u 12, 1 u 18 korter dan je lijf vroeg. Stress tot nu toe laag.");
  });

  it("pending and missing sleep: 'Komt met je slaap' / 'Geen slaap ontvangen'", () => {
    expect(recoveryWord(nl, f.nightPending)).toEqual({ word: "Komt met je slaap", mode: "pending" });
    expect(sleepWord(nl, f.nightPending)).toEqual({ word: "Komt met je slaap", mode: "pending" });
    expect(recoveryWord(nl, f.nightMissing)).toEqual({ word: "Geen slaap ontvangen", mode: "missing" });
    expect(plain(recoveryLine(nl, f.nightMissing, false))).toBe("Herstel en slaap slaan we vandaag over; de rest weet je al.");
  });

  it("learning: raw values as words and per-domain counts", () => {
    setActiveLang("nl");
    expect(n(recoveryWord(nl, f.learning).word)).toBe("HRV 49 ms");
    expect(plain(recoveryLine(nl, f.learning, false))).toBe("Nog 9 dagen tot we weten wat normaal is voor jou.");
    expect(performingWord(nl, f.learning)).toEqual({ word: "2 trainingen", mode: "learning" });
    // The word is the raw "2 trainingen", so the line names the sports; without types it falls back to the count.
    expect(plain(performingLine(nl, f.learning, false))).toMatch(/^(Basketbal|Yoga)( en (basketbal|yoga))?\. Belasting: over 23 dagen kennen we je normale week\.$/);
    const quiet = { ...f.learning, performing: { ...f.learning.performing, days: f.learning.performing.days.map((d) => ({ ...d, typeKeys: [] })) } };
    expect(plain(performingLine(nl, quiet, false))).toBe("2 trainingen deze week. Belasting: over 23 dagen kennen we je normale week.");
    expect(sleepWord(nl, f.learning)).toEqual({ word: "Goed geslapen", mode: "word" });
  });

  it("no workouts in 28 days says what counts", () => {
    expect(performingWord(nl, f.noTraining).word).toBe("Nog geen trainingen");
    expect(plain(performingLine(nl, f.noTraining, false))).toMatch(/^In 4 weken zag je horloge geen training\. Telt mee:/);
  });

  it("after a session and in the evening Presteren names today's session; evening Slaap is the day's battery", () => {
    setActiveLang("nl");
    expect(plain(performingLine(nl, f.afterSession, false))).toBe("Vandaag: yoga 0:45, licht. 5 trainingen deze week, iets meer dan je normale week.");
    expect(n(plain(sleepLine(nl, f.evening)))).toBe("Stress vandaag laag. Body Battery zakte van 61 naar 31. Slapen rond 22:45.");
    expect(sleepWord(nl, f.eveningBusy).word).toBe("Druk geweest");
    expect(sleepWord(nl, f.evening).word).toBe("Korte slaap"); // IN_LINE: the morning word stays
  });

  it("BEHIND with all three off names all three", () => {
    setActiveLang("nl");
    expect(n(plain(recoveryLine(nl, f.restDay, false)))).toBe("HRV 41 ms, rusthartslag 58 en Body Battery 34: alle drie anders dan je normaal.");
  });
});

describe("healing words and the strip summary", () => {
  it("words every healing state, and an unknown code falls back to a dash", () => {
    const states: HealingState[] = ["NEW", "IMPROVING", "ON_TRACK", "UNCHANGED", "WORSE", "SLOWER_THAN_USUAL", "NEARLY_GONE"];
    expect(states.map((h) => healingWord(en, { healingState: h }))).toEqual(["New", "Getting better", "On track", "No change yet", "Reported worse", "Slower than usual", "Almost gone"]);
    expect(healingWord(nl, { healingState: "HEALING" as HealingState })).toBe("—");
  });

  it("the wide sentence: the last answer, then the usual duration or 'de Ne keer'", () => {
    expect(n(spotSentence(nl, f.calf))).toBe("Laatst iets beter. Bij jou meestal weg na 5–6 dagen.");
    expect(spotSentence(nl, f.knee)).toBe("De 1e keer dat we dit volgen.");
    expect(spotSentence(en, { ...f.knee, earlierEpisodes: 1 })).toBe("The 2nd time we track this.");
  });

  it("Meegenomen: the served energy and answers, then the advice", () => {
    setActiveLang("nl");
    expect(n(doneSummary(nl, f.evening))).toMatch(/^je voelt je oké, rechter .*kuit zelfde en linkerknie beter\. Je advies: Rustige dag\.$/);
  });
});
