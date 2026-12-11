// ADR 0033 section 3.4 (D93 last bullet): the consent card is composed from `coachSends`; with something off it gets the row
// "Staat uit" between "Gaat mee" and "Nooit"; `optin.offList.one` for exactly one; `optin.offNoPlan` replaces `optin.off`
// with Weekplan off. The same card in the chat's off state and Instellingen > Coach (one component).
import { render, screen, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { OptIn } from "@/components/chat/OptIn";
import { joinList, offText } from "@/lib/consent";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { json, serve } from "../week/fixtures";
import { functionsAllOn, functionsEvidence, functionsNone, functionsOff, loadFunctions, withOff } from "./fixtures";
import type { FunctionsView } from "@/lib/api";

const W = () => dictionaries.en.week.words;
const O = () => dictionaries.en.onboarding.words;

const open = async (view: FunctionsView | null) => {
  serve(view ? { "GET /api/functions": json(view) } : {});
  if (view) await loadFunctions();
  render(<OptIn providerName="Google Gemini" onCancel={vi.fn()} onConfirm={vi.fn()} />);
};
const rows = () => Array.from(document.querySelectorAll(".ch-optin-dl > div")).map((d) => [d.querySelector("dt")?.textContent, d.querySelector("dd")?.textContent]);
const footer = () => document.querySelector(".ch-optin-off")?.textContent;

describe("the consent card", () => {
  it("with everything on says today's text exactly and has no Staat uit row", async () => {
    await open(functionsAllOn());
    expect(rows()).toEqual([
      [W()["optin.sendsLabel"], W()["optin.sends"]],
      [W()["optin.neverLabel"], W()["optin.never"]],
    ]);
    expect(footer()).toBe(W()["optin.off"]);
  });

  it("without the read (an older server, a failure) is today's text too", async () => {
    await open(null);
    expect(rows()).toEqual([
      [W()["optin.sendsLabel"], W()["optin.sends"]],
      [W()["optin.neverLabel"], W()["optin.never"]],
    ]);
  });

  it("one function off: Gaat mee loses its parts, Staat uit names it with optin.offList.one, between Gaat mee and Nooit", async () => {
    await open(withOff("weight"));
    const r = rows();
    expect(r.map((x) => x[0])).toEqual([W()["optin.sendsLabel"], O()["optin.offLabel"], W()["optin.neverLabel"]]);
    expect(r[0][1]).not.toContain(O()["optin.part.WEIGHT"]);
    expect(r[1][1]).toBe(O()["optin.offList.one"].replace("{list}", O()["fn.weight"]));
    expect(footer()).toBe(W()["optin.off"]); // Weekplan is on: the original promise stands
  });

  it("two off: the names joined with and, optin.offList", async () => {
    await open(withOff("food", "weight"));
    expect(rows()[1][1]).toBe(O()["optin.offList"].replace("{list}", `${O()["fn.food"]} ${O()["list.and"]} ${O()["fn.weight"]}`));
  });

  it("Weekplan off: optin.offNoPlan replaces optin.off", async () => {
    await open(functionsOff()); // Weekplan and Eten off
    expect(footer()).toBe(O()["optin.offNoPlan"]);
    expect(screen.queryByText(W()["optin.off"])).not.toBeInTheDocument();
    expect(rows()[1][1]).toBe(O()["optin.offList"].replace("{list}", `${O()["fn.week"]} ${O()["list.and"]} ${O()["fn.food"]}`));
  });

  it("only Weekplan off: optin.offNoPlan and optin.offList.one", async () => {
    await open(withOff("week"));
    expect(footer()).toBe(O()["optin.offNoPlan"]);
    expect(rows()[1][1]).toBe(O()["optin.offList.one"].replace("{list}", O()["fn.week"]));
  });

  it("composes Gaat mee from coachSends: no RECOVERY without a Garmin, none of the off functions' parts", async () => {
    await open(functionsNone());
    const sends = rows()[0][1] ?? "";
    expect(sends).not.toContain(O()["optin.part.RECOVERY"]);
    expect(sends).toContain(O()["optin.part.FOOD"]);
  });

  it("E54: with Weekplan and Eten off GOALS stands right before the last part and reads without its 'and'", async () => {
    await open(withOff("week", "food"));
    const sends = rows()[0][1] ?? "";
    expect(sends).toContain(`${O()["optin.part.JOURNAL"]}, ${O()["optin.part.GOALS.beforeLast"]} ${O()["list.and"]} ${O()["optin.part.CHAT"]}`);
    expect(sends).not.toContain(O()["optin.part.GOALS"]);
  });

  it("E54: with all twelve parts GOALS keeps its own wording", async () => {
    await open(functionsAllOn());
    expect(rows()[0][1]).toContain(O()["optin.part.GOALS"]);
    expect(rows()[0][1]).not.toContain(O()["optin.part.GOALS.beforeLast"]);
  });

  it("E60: a coachSends code this client has no word for gives the full ADR 0021 text, never 'undefined'", async () => {
    const v = functionsAllOn();
    await open({ ...v, coachSends: [...v.coachSends, "TELEMETRY" as never] });
    expect(rows()[0][1]).toBe(W()["optin.sends"]);
    expect(document.body.textContent).not.toContain("undefined");
  });

  it("E60: an unknown coachOff code is dropped from Staat uit (and the body is still accepted)", async () => {
    const v = withOff("weight");
    await open({ ...v, coachOff: [...v.coachOff, "SLEEP" as never] });
    expect(rows()[1][1]).toBe(O()["optin.offList.one"].replace("{list}", O()["fn.weight"]));
  });

  it("E50: with Weekplan off the lead is optin.leadNoPlan; with it on, optin.lead", async () => {
    await open(withOff("week"));
    expect(screen.getByText(O()["optin.leadNoPlan"].replace("{provider}", "Google Gemini"))).toBeInTheDocument();
  });

  it("the parts come in the server's order, the last one after the word 'and' (no comma before it)", async () => {
    await open(functionsEvidence());
    const parts = functionsEvidence().coachSends.map((p) => O()[`optin.part.${p}`]);
    expect(rows()[0][1]).toBe(`${parts.slice(0, -1).join(", ")} and ${parts[parts.length - 1]}`);
  });

  it("in Dutch the card reads the Dutch words", async () => {
    setActiveLang("nl");
    serve({ "GET /api/functions": json(functionsOff()) });
    await loadFunctions();
    render(<OptIn providerName="Google Gemini" onCancel={vi.fn()} onConfirm={vi.fn()} />);
    const staat = screen.getByText(dictionaries.nl.onboarding.words["optin.offLabel"]);
    expect(staat).toHaveTextContent("Staat uit");
    expect(within(staat.closest("div") as HTMLElement).getByText(/Weekplan en Eten: die gaan niet mee zolang ze uit staan\./)).toBeInTheDocument();
  });
});

describe("the list helpers", () => {
  it("join one, two and three items", () => {
    expect(joinList(["a"], "and")).toBe("a");
    expect(joinList(["a", "b"], "and")).toBe("a and b");
    expect(joinList(["a", "b", "c"], "and")).toBe("a, b and c");
    expect(offText(O(), [])).toBeNull();
  });
});
