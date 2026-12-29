// ADR 0033 section 2 (the flow) and D94, O5 web: /welkom, each step's writes and its failure line, resume at every step and on
// focus, finish from each exit, and the three paths (Ja + key, Ja + Later koppelen, Nee) walked to the end on a stateful fake server.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { Welkom } from "@/components/onboarding/Welkom";
import type { FunctionsView, OnboardingStep } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { connection, json, NO_CONNECTION, problem, profile, serve, type Routes } from "../week/fixtures";
import { stubWidth } from "./ro";
import { functionsEvidence, functionsNone, functionsPending } from "../functions/fixtures";

const router = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/welkom" }));

const O = () => dictionaries.en.onboarding.words;
const W = () => dictionaries.en.week.words;

const onboarding = (step: OnboardingStep, show = true) => json({ show, step, completedAt: show ? null : "2026-12-05T09:14:03Z", completedVia: show ? null : "DONE" });
const unanswered = (): FunctionsView => ({ ...functionsPending(), garminAnswer: null });
const connected = (): FunctionsView => ({ ...functionsEvidence(), garminAnswer: "YES" });

/** The writes seen so far as "METHOD path body". */
const writes = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls
    .filter((c) => ((c[1] as RequestInit | undefined)?.method ?? "GET") !== "GET")
    .map((c) => `${(c[1] as RequestInit).method} ${c[0]} ${String((c[1] as RequestInit).body ?? "")}`);

const page = async (routes: Routes) => {
  const fetch = serve({ "PUT /api/onboarding": json({}), "POST /api/onboarding/finish": json({}), ...routes });
  render(<Welkom />);
  return fetch;
};
const heading = () => screen.getByRole("heading", { level: 1 });

beforeEach(() => {
  router.push.mockReset();
  router.replace.mockReset();
  window.history.replaceState(null, "", "/welkom");
});

describe("who sees /welkom", () => {
  it("show false closes it onto Vandaag: no step is drawn", async () => {
    await page({ "GET /api/onboarding": onboarding("COACH", false) });
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(screen.queryByRole("heading", { level: 1 })).not.toBeInTheDocument();
  });

  it.each([
    ["a 404 of an older server", () => problem(404, "NOT_FOUND")],
    ["a 500", () => problem(500, "BOOM")],
    ["a network error", () => new Error("down")],
    ["an odd body", () => json({ nope: 1 })],
  ])("%s is no flow: Vandaag", async (_name, answer) => {
    await page({ "GET /api/onboarding": answer() });
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  });
});

describe("resume: the server's step wins on load, at every step", () => {
  it.each<[OnboardingStep, string]>([
    ["WELCOME", "Welcome to OpenCoach"],
    ["GARMIN", "Do you have a Garmin?"],
    ["FUNCTIONS", "What do you want to use?"],
    ["COACH", "Turn on the coach"],
  ])("%s", async (step, title) => {
    window.history.replaceState(null, "", "/welkom?step=garmin"); // a stale URL never wins
    await page({
      "GET /api/onboarding": onboarding(step),
      "GET /api/functions": json(step === "GARMIN" ? unanswered() : connected()),
      "GET /api/coach/connection": json(connection()),
      "GET /api/coach/profile": json(profile({ enabled: false })),
    });
    expect(await screen.findByRole("heading", { level: 1, name: new RegExp(title, "i") })).toBeInTheDocument();
    expect(window.location.search).toBe(step === "WELCOME" ? "" : `?step=${{ GARMIN: "garmin", FUNCTIONS: "functies", COACH: "coach" }[step as "GARMIN"]}`);
  });

  it("the heading's spoken label is the caption and the title; focus is on it", async () => {
    await page({ "GET /api/onboarding": onboarding("GARMIN"), "GET /api/functions": json(unanswered()) });
    const h = await screen.findByRole("heading", { level: 1 });
    expect(h).toHaveAccessibleName("Step 1 of 3, Garmin. Do you have a Garmin?");
    await waitFor(() => expect(document.activeElement).toBe(h));
    expect(screen.getByText("Step 1 of 3 · Garmin")).toHaveAttribute("aria-hidden", "true"); // the caption is not read twice
  });

  it("the window regaining focus: show false closes an open flow onto Vandaag", async () => {
    let show = true;
    await page({ "GET /api/onboarding": () => onboarding("GARMIN", show), "GET /api/functions": json(unanswered()) });
    await screen.findByRole("heading", { level: 1 });
    show = false;
    act(() => void window.dispatchEvent(new Event("focus")));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  });

  it("the window regaining focus: another device's step is followed, without a write", async () => {
    let step: OnboardingStep = "GARMIN";
    const fetch = await page({ "GET /api/onboarding": () => onboarding(step), "GET /api/functions": json(connected()) });
    await screen.findByRole("heading", { level: 1, name: /Do you have a Garmin|Connected/ });
    step = "FUNCTIONS";
    act(() => void window.dispatchEvent(new Event("focus")));
    expect(await screen.findByRole("heading", { level: 1, name: /What do you want to use/ })).toBeInTheDocument();
    expect(writes(fetch)).toEqual([]);
  });
});

describe("Welkom", () => {
  const welcome = (extra: Routes = {}) => page({ "GET /api/onboarding": onboarding("WELCOME"), "GET /api/functions": json(unanswered()), ...extra });

  it("lists the three steps, no caption, and Beginnen writes step GARMIN before it moves", async () => {
    const fetch = await welcome();
    await screen.findByRole("heading", { level: 1, name: O()["welcome.title"] });
    expect(screen.getAllByRole("listitem").map((l) => l.textContent)).toEqual([O()["welcome.step.garmin"], O()["welcome.step.functions"], O()["welcome.step.coach"]]);
    expect(screen.queryByText(/Step \d of 3/)).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["welcome.start"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /Do you have a Garmin/ })).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/onboarding {"step":"GARMIN"}']);
    expect(window.location.search).toBe("?step=garmin");
  });

  it("a failed step write keeps the person on Welkom with the one failure line and a retry", async () => {
    let ok = false;
    await welcome({ "PUT /api/onboarding": () => (ok ? json({}) : problem(500, "BOOM")) });
    await userEvent.click(await screen.findByRole("button", { name: O()["welcome.start"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(O()["fn.saveFailed"]);
    expect(heading()).toHaveTextContent(O()["welcome.title"]);
    ok = true;
    await userEvent.click(screen.getByRole("button", { name: O()["fn.retry"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /Do you have a Garmin/ })).toBeInTheDocument();
  });

  it("Later finishes LATER and goes to Vandaag", async () => {
    const fetch = await welcome();
    await userEvent.click(await screen.findByRole("button", { name: O()["welcome.later"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(writes(fetch)).toEqual(['POST /api/onboarding/finish {"via":"LATER"}']);
  });

  it("a failed finish stays on Welkom with the failure line", async () => {
    await welcome({ "POST /api/onboarding/finish": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("button", { name: O()["welcome.later"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(O()["fn.saveFailed"]);
    expect(router.replace).not.toHaveBeenCalled();
  });
});

describe("step 1: Garmin", () => {
  const step1 = (view: FunctionsView, extra: Routes = {}) => page({ "GET /api/onboarding": onboarding("GARMIN"), "GET /api/functions": json(view), ...extra });

  it("no answer yet: the Ja / Nee track with nothing chosen and no Primary", async () => {
    await step1(unanswered());
    const track = await screen.findByRole("radiogroup", { name: O()["garmin.title"] });
    expect(within(track).getAllByRole("radio").map((r) => r.getAttribute("aria-checked"))).toEqual(["false", "false"]);
    expect(screen.queryByRole("button", { name: O()["garmin.connect"] })).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/key/i)).not.toBeInTheDocument();
  });

  it("Ja saves the answer YES and the part under the track swaps to the facts and the key form", async () => {
    const fetch = await step1(unanswered(), { "PUT /api/functions/garmin": json(functionsPending()) });
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.yes"] }));
    expect(await screen.findByText(O()["garmin.lede"])).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/functions/garmin {"answer":"YES"}']);
    for (const k of ["read", "own", "hidden", "revoke"] as const) {
      expect(screen.getByText(O()[`garmin.fact.${k}.label`])).toBeInTheDocument();
      expect(screen.getByText(O()[`garmin.fact.${k === "revoke" ? "revoke.web" : k}`])).toBeInTheDocument(); // the web's key has its own card
    }
    expect(screen.getByLabelText(dictionaries.en.settings.connection.keyLabel)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: O()["garmin.later"] })).toBeInTheDocument();
    expect(screen.getByText(O()["garmin.how"])).toBeInTheDocument();
  });

  it.each(["nl", "en"] as const)("#188 - the place of the key is called what its card on the settings page is called (%s)", (lang) => {
    const { onboarding, settings } = dictionaries[lang];
    for (const k of ["garmin.fact.revoke.web", "nogarmin.later.web"] as const) expect(onboarding.words[k]).toContain(` › ${settings.connection.title}`);
  });

  it("a failed answer write shows the failure line", async () => {
    await step1(unanswered(), { "PUT /api/functions/garmin": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.yes"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(O()["fn.saveFailed"]);
  });

  it("409 GARMIN_CONNECTED shows its own words and reads the view again", async () => {
    let reads = 0;
    await step1(unanswered(), { "GET /api/functions": () => (reads++, json(reads > 1 ? connected() : unanswered())), "PUT /api/functions/garmin": problem(409, "GARMIN_CONNECTED") });
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.no"] }));
    await waitFor(() => expect(screen.getByText(O()["garmin.ok"])).toBeInTheDocument()); // the re-read: CONNECTED
  });

  it("Nee: the Zonder Garmin screen, and Verder zonder Garmin writes step FUNCTIONS", async () => {
    const fetch = await step1(unanswered(), { "PUT /api/functions/garmin": json(functionsNone()), "GET /api/coach/profile": json(profile()) });
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.no"] }));
    expect(await screen.findByRole("heading", { level: 2, name: O()["nogarmin.title"] })).toBeInTheDocument();
    for (const k of ["works.label", "works", "not.label", "not", "later.web"] as const) expect(screen.getByText(O()[`nogarmin.${k}`])).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["nogarmin.next"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /What do you want to use/ })).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/functions/garmin {"answer":"NO"}', 'PUT /api/onboarding {"step":"FUNCTIONS"}']);
  });

  it("YES + PENDING on load: the key form; Later koppelen writes step FUNCTIONS and saves no key", async () => {
    const fetch = await step1(functionsPending(), { "GET /api/coach/profile": json(profile()) });
    await userEvent.click(await screen.findByRole("button", { name: O()["garmin.later"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /What do you want to use/ })).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/onboarding {"step":"FUNCTIONS"}']);
  });

  const typeKey = async (key: string) => {
    await userEvent.type(await screen.findByLabelText(dictionaries.en.settings.connection.keyLabel), key);
    await userEvent.click(screen.getByRole("button", { name: O()["garmin.connect"] }));
  };

  it("a saved key calls POST /api/sync once without a second tap, shows garmin.ok and Verder, and does not advance", async () => {
    let syncs = 0;
    const fetch = await step1(functionsPending(), {
      "PUT /api/garmin/key": json({ state: "CONNECTED", source: "UI", managedByEnvironment: false, keySetAt: "2026-12-06T10:00:00Z", expiresOn: null, daysUntilExpiry: null, rejectedAt: null, rejectedReason: null }),
      "POST /api/sync": () => (syncs++, new Response(null, { status: 202 })),
    });
    await typeKey("FAKE-KEY-123");
    expect(await screen.findByText(O()["garmin.ok"])).toBeInTheDocument();
    await waitFor(() => expect(syncs).toBe(1));
    expect(screen.getByRole("button", { name: O()["garmin.next"] })).toBeInTheDocument();
    expect(heading()).toHaveTextContent(/Do you have a Garmin/); // no auto-advance
    expect(writes(fetch).filter((w) => w.startsWith("PUT /api/onboarding"))).toEqual([]);
    expect(writes(fetch)[0]).toBe('PUT /api/garmin/key {"apiKey":"FAKE-KEY-123"}');
    expect(document.body.innerHTML).not.toContain("FAKE-KEY-123"); // never kept client-side beyond the request
  });

  it.each([
    ["202", 202],
    ["409 (already running)", 409],
  ])("POST /api/sync answering %s is success", async (_n, status) => {
    await step1(functionsPending(), { "PUT /api/garmin/key": json({}), "POST /api/sync": new Response(null, { status }) });
    await typeKey("FAKE-KEY");
    expect(await screen.findByText(O()["garmin.ok"])).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("503 on the sync shows the existing sync words and still shows garmin.ok", async () => {
    await step1(functionsPending(), { "PUT /api/garmin/key": json({}), "POST /api/sync": json({ reason: "no key file" }, 503) });
    await typeKey("FAKE-KEY");
    expect(await screen.findByText(dictionaries.en.settings.connection.syncDisabled("no key file"))).toBeInTheDocument();
    expect(screen.getByText(O()["garmin.ok"])).toBeInTheDocument();
  });

  it("a refused key: the existing words under the field, focus on the field, no sync, the key cleared", async () => {
    const fetch = await step1(functionsPending(), { "PUT /api/garmin/key": problem(422, "KEY_REJECTED") });
    await typeKey("BAD-KEY-999");
    const field = screen.getByLabelText(dictionaries.en.settings.connection.keyLabel);
    const alert = await screen.findByRole("alert");
    expect(alert.id).toBe(field.getAttribute("aria-describedby"));
    expect(field).toHaveAttribute("aria-invalid", "true");
    await waitFor(() => expect(document.activeElement).toBe(field));
    expect(field).toHaveValue("");
    expect(fetch.calls()).not.toContain("POST /api/sync");
    expect(screen.queryByText(O()["garmin.ok"])).not.toBeInTheDocument();
  });

  it("CONNECTED on load: the result line and Verder, no track", async () => {
    await step1(connected());
    expect(await screen.findByText(O()["garmin.ok"])).toBeInTheDocument();
    expect(screen.queryByRole("radiogroup")).not.toBeInTheDocument();
  });

  it("without the functions view (a failed read) the existing load error and a retry", async () => {
    await step1(unanswered(), { "GET /api/functions": problem(500, "BOOM") });
    expect(await screen.findByRole("alert")).toHaveTextContent(dictionaries.en.status.loadError);
  });
});

describe("step 2: Functies", () => {
  const step2 = (view: FunctionsView, extra: Routes = {}) =>
    page({ "GET /api/onboarding": onboarding("FUNCTIONS"), "GET /api/functions": json(view), "GET /api/coach/profile": json(profile({ weightDirection: null })), ...extra });

  it("the title, the lede for CONNECTED, always-on line, four switch rows (Energie included), no coach row and no Garmin block", async () => {
    await step2(connected());
    expect(await screen.findByRole("heading", { level: 1, name: /What do you want to use/ })).toBeInTheDocument();
    expect(screen.getByText(O()["fn.lede"])).toBeInTheDocument();
    expect(screen.getByText(O()["fn.always"])).toBeInTheDocument();
    expect(screen.getAllByRole("switch").map((s) => s.getAttribute("aria-checked") ?? (s as HTMLInputElement).checked)).toHaveLength(4);
    expect(screen.queryByText(O()["coach.name"])).not.toBeInTheDocument();
    expect(screen.queryByText(O()["fn.connectGarmin"])).not.toBeInTheDocument();
    expect(screen.getByText("Step 2 of 3 · Functions")).toBeInTheDocument();
  });

  it("the lede is the no-Garmin one for PENDING and NONE", async () => {
    await step2(functionsPending());
    expect(await screen.findByText(O()["fn.lede.noGarmin"])).toBeInTheDocument();
  });

  it("a tap saves the switch (PUT /api/functions/food), the done line comes from the 200 body, no follow-up GET", async () => {
    const off = { ...connected(), food: { on: false, why: null } };
    const fetch = await step2(connected(), { "PUT /api/functions/food": json(off) });
    const getsBefore = () => fetch.calls().filter((c) => c === "GET /api/functions").length;
    await screen.findByRole("switch", { name: O()["fn.food"] });
    const n = getsBefore();
    await userEvent.click(screen.getByRole("switch", { name: O()["fn.food"] }));
    expect(await screen.findByText(O()["fn.done.food.off"])).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/functions/food {"on":false}']);
    expect(getsBefore()).toBe(n);
  });

  it("a failed save returns the switch and shows fn.saveFailed with a retry", async () => {
    await step2(connected(), { "PUT /api/functions/food": problem(500, "BOOM") });
    const sw = await screen.findByRole("switch", { name: O()["fn.food"] });
    await userEvent.click(sw);
    expect(await screen.findByRole("alert")).toHaveTextContent(O()["fn.saveFailed"]);
    expect(screen.getByRole("button", { name: O()["fn.retry"] })).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole("switch", { name: O()["fn.food"] })).toBeChecked());
  });

  it("the weight direction track shows while Eten or Gewicht is on, nothing chosen, and saves with the default pace", async () => {
    const fetch = await step2(connected(), { "PUT /api/coach/profile": json(profile({ weightDirection: "LOSE" })) });
    const track = await screen.findByRole("radiogroup", { name: O()["fn.dir.title"] });
    expect(within(track).getAllByRole("radio").map((r) => r.getAttribute("aria-checked"))).toEqual(["false", "false", "false"]);
    // ADR 0051: the help question under the switches says "Can wait." too until it is answered; the weight question's own line is the one in its section
    expect(within(document.querySelector(".ob-dir") as HTMLElement).getByText(O()["fn.dir.later"])).toBeInTheDocument();
    await userEvent.click(within(track).getByRole("radio", { name: dictionaries.en.food.words["profile.direction.short.LOSE"] }));
    await waitFor(() => expect(writes(fetch).some((w) => w.startsWith("PUT /api/coach/profile"))).toBe(true));
    const sent = JSON.parse(writes(fetch).find((w) => w.startsWith("PUT /api/coach/profile"))!.replace("PUT /api/coach/profile ", ""));
    expect(sent).toMatchObject({ weightDirection: "LOSE", weightPaceKgPerWeek: 0.5 });
    expect(sent).not.toHaveProperty("fixedMeals");
  });

  it("a failed direction write shows the failure line and the answer stays unchosen", async () => {
    await step2(connected(), { "PUT /api/coach/profile": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("radio", { name: dictionaries.en.food.words["profile.direction.short.HOLD"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(O()["fn.saveFailed"]);
    expect(screen.getByRole("radio", { name: dictionaries.en.food.words["profile.direction.short.HOLD"] })).toHaveAttribute("aria-checked", "false");
  });

  it("with both Eten and Gewicht off there is no direction track", async () => {
    await step2({ ...connected(), food: { on: false, why: null }, weight: { on: false, why: null } });
    await screen.findByRole("switch", { name: O()["fn.food"] });
    expect(screen.queryByRole("radiogroup", { name: O()["fn.dir.title"] })).not.toBeInTheDocument();
  });

  it("Verder writes step COACH; Terug writes step GARMIN", async () => {
    const fetch = await step2(connected(), { "GET /api/coach/connection": json(connection()) });
    await userEvent.click(await screen.findByRole("button", { name: O()["fn.next"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /Turn on the coach/ })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["step.back"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /Step 2 of 3/ })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["step.back"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /Step 1 of 3, Garmin/ })).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/onboarding {"step":"COACH"}', 'PUT /api/onboarding {"step":"FUNCTIONS"}', 'PUT /api/onboarding {"step":"GARMIN"}']);
  });

  it("a failed Verder write keeps step 2 with the failure line", async () => {
    await step2(connected(), { "PUT /api/onboarding": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("button", { name: O()["fn.next"] }));
    expect(await screen.findByText(O()["fn.saveFailed"], { exact: false })).toBeInTheDocument();
    expect(heading()).toHaveTextContent(/What do you want to use/);
  });

  it("the preview is outside the accessibility tree: the live Vandaag and the chrome are aria-hidden and inert", async () => {
    stubWidth(1000);
    await step2(connected());
    await screen.findByRole("switch", { name: O()["fn.food"] });
    await waitFor(() => expect(document.querySelector(".ob-preview")).not.toBeNull());
    const aside = document.querySelector(".ob-preview")!;
    expect(aside).toHaveAttribute("aria-hidden", "true");
    expect(aside).toHaveAttribute("inert");
    expect(aside.querySelector("iframe")).toHaveAttribute("src", "/welkom/preview");
    const nav = document.querySelector("nav.ob-nav")!;
    expect(nav).toHaveAttribute("aria-hidden", "true");
    expect(nav).toHaveAttribute("inert");
    expect(screen.queryByRole("navigation")).not.toBeInTheDocument();
    expect(within(nav as HTMLElement).queryByText("Settings")).not.toBeInTheDocument(); // without Instellingen
  });

  it("the preview tab bar follows the switches: a tab of an off function stays drawn as data-on=false for the shrink", async () => {
    await step2({ ...connected(), food: { on: false, why: null } });
    await screen.findByRole("switch", { name: O()["fn.food"] });
    const tabs = Array.from(document.querySelectorAll("nav.ob-nav li")).map((li) => [li.textContent, li.getAttribute("data-on")]);
    expect(tabs).toEqual([["Today", "true"], ["Energy", "false"], ["Coach", "true"], ["Food", "false"], ["Week", "true"], ["Over time", "true"]]);
  });
});

describe("step 3: De coach", () => {
  const step3 = (extra: Routes = {}, view: FunctionsView = connected()) =>
    page({
      "GET /api/onboarding": onboarding("COACH"),
      "GET /api/functions": json(view),
      "GET /api/coach/connection": json(connection()),
      "GET /api/coach/profile": json(profile({ enabled: false })),
      ...extra,
    });

  it("a model is linked: the consent card inline with Zet aan and Zonder coach verder; the card's own title is the h1, not a second heading", async () => {
    await step3();
    expect(await screen.findByRole("button", { name: W()["optin.confirm"] })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: O()["coach.without"] })).toBeInTheDocument();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
    expect(screen.queryByRole("heading", { level: 2 })).not.toBeInTheDocument();
    expect(screen.getByText(W()["optin.sendsLabel"])).toBeInTheDocument();
    expect(screen.getByText("Step 3 of 3 · The coach")).toBeInTheDocument();
  });

  it("Zonder coach verder finishes DONE and goes to Vandaag, the coach stays off (no profile write)", async () => {
    const fetch = await step3();
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.without"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(writes(fetch)).toEqual(['POST /api/onboarding/finish {"via":"DONE"}']);
  });

  it("Zet aan writes enabled, shows coach.onDone; Kennismaken finishes DONE and opens the Coach tab", async () => {
    const fetch = await step3({ "PUT /api/coach/profile": json(profile({ enabled: true })) });
    await userEvent.click(await screen.findByRole("button", { name: W()["optin.confirm"] }));
    expect(await screen.findByText(W()["coach.onDone"])).toBeInTheDocument();
    expect(JSON.parse(writes(fetch)[0].replace("PUT /api/coach/profile ", ""))).toMatchObject({ enabled: true });
    expect(screen.queryByRole("button", { name: W()["optin.confirm"] })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["coach.meet"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/coach"));
    expect(writes(fetch)[1]).toBe('POST /api/onboarding/finish {"via":"DONE"}');
  });

  it("after Zet aan, Naar Vandaag finishes DONE and goes to Vandaag", async () => {
    await step3({ "PUT /api/coach/profile": json(profile({ enabled: true })) });
    await userEvent.click(await screen.findByRole("button", { name: W()["optin.confirm"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.toToday"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
  });

  it("a failed Zet aan shows Niet opgeslagen and stays on the card", async () => {
    await step3({ "PUT /api/coach/profile": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("button", { name: W()["optin.confirm"] }));
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["action.notSaved"]);
    expect(screen.getByRole("button", { name: W()["optin.confirm"] })).toBeInTheDocument();
  });

  it("Staat uit shows with Weekplan and Eten off", async () => {
    await step3({}, { ...connected(), week: { on: false, why: null }, food: { on: false, why: null }, coachOff: ["WEEK", "FOOD"] });
    expect(await screen.findByText(O()["optin.offLabel"])).toBeInTheDocument();
    expect(screen.getByText(O()["optin.offNoPlan"])).toBeInTheDocument();
  });

  it("no model: coach.noModel and Taalmodel koppelen opens the existing model form in place; Later finishes DONE to Vandaag", async () => {
    const fetch = await step3({ "GET /api/coach/connection": json(NO_CONNECTION) });
    expect(await screen.findByText(O()["coach.noModel"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: W()["optin.confirm"] })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["coach.connect"] }));
    expect(await screen.findByLabelText(W()["model.url"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: O()["coach.connect"] })).not.toBeInTheDocument();
    expect(writes(fetch)).toEqual([]);
  });

  it("no model: Later finishes DONE to Vandaag with the coach off", async () => {
    const fetch = await step3({ "GET /api/coach/connection": json(NO_CONNECTION) });
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.later"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(writes(fetch)).toEqual(['POST /api/onboarding/finish {"via":"DONE"}']);
  });

  it("a failed finish keeps step 3 with the failure line", async () => {
    await step3({ "POST /api/onboarding/finish": problem(500, "BOOM") });
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.without"] }));
    expect(await screen.findByText(O()["fn.saveFailed"], { exact: false })).toBeInTheDocument();
    expect(router.replace).not.toHaveBeenCalled();
  });

  it("the browser's back writes the step it lands on", async () => {
    const fetch = await step3();
    await screen.findByRole("button", { name: W()["optin.confirm"] });
    window.history.replaceState(null, "", "/welkom?step=functies");
    act(() => void window.dispatchEvent(new PopStateEvent("popstate")));
    expect(await screen.findByRole("heading", { level: 1, name: /What do you want to use/ })).toBeInTheDocument();
    expect(writes(fetch)).toEqual(['PUT /api/onboarding {"step":"FUNCTIONS"}']);
  });
});

/** A stateful fake of the server for the three paths. */
function world(start: FunctionsView) {
  let view = start;
  let step: OnboardingStep = "WELCOME";
  let done = false;
  const routes: Routes = {
    "GET /api/onboarding": () => json({ show: !done, step, completedAt: null, completedVia: null }),
    "PUT /api/onboarding": (b) => ((step = (b as { step: OnboardingStep }).step), json({})),
    "POST /api/onboarding/finish": () => ((done = true), json({})),
    "GET /api/functions": () => json(view),
    "PUT /api/functions/garmin": (b) => ((view = (b as { answer: string }).answer === "NO" ? functionsNone() : { ...functionsPending(), garminAnswer: "YES" }), json(view)),
    "PUT /api/garmin/key": () => ((view = connected()), json({})),
    "POST /api/sync": () => new Response(null, { status: 202 }),
    "GET /api/sync/status": json({ enabled: true, disabledReason: null, running: true, lastRun: null, streams: [], backfill: { daysPlanned: 180, daysIn: 5, daysWithData: 2, normalNeeds: 14, complete: false, active: true } }),
    "GET /api/coach/profile": json(profile({ enabled: false, weightDirection: null })),
    "GET /api/coach/connection": json(connection()),
  };
  return routes;
}

describe("the three paths walk to the end", () => {
  it("Ja + key: Beginnen, Ja, key, Verder, Verder, Zonder coach verder", async () => {
    const fetch = serve(world({ ...unanswered() }));
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: O()["welcome.start"] }));
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.yes"] }));
    await userEvent.type(await screen.findByLabelText(dictionaries.en.settings.connection.keyLabel), "FAKE-KEY");
    await userEvent.click(screen.getByRole("button", { name: O()["garmin.connect"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["garmin.next"] }));
    expect(await screen.findByText(/Fetching · 5 of 180 days/)).toBeInTheDocument(); // the strip in step 2
    await userEvent.click(await screen.findByRole("button", { name: O()["fn.next"] }));
    expect(await screen.findByText(/Fetching · 5 of 180 days/)).toBeInTheDocument(); // and in step 3
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.without"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(writes(fetch).map((w) => w.split(" ").slice(0, 2).join(" "))).toEqual([
      "PUT /api/onboarding",
      "PUT /api/functions/garmin",
      "PUT /api/garmin/key",
      "POST /api/sync",
      "PUT /api/onboarding",
      "PUT /api/onboarding",
      "POST /api/onboarding/finish",
    ]);
  });

  it("Ja + Later koppelen: no key write, no sync; step 2 shows the no-key strip whose Koppelen goes back to step 1", async () => {
    const fetch = serve(world({ ...unanswered() }));
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: O()["welcome.start"] }));
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.yes"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["garmin.later"] }));
    expect(await screen.findByText(O()["strip.noKey"])).toBeInTheDocument();
    expect(screen.getByText(O()["fn.lede.noGarmin"])).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: O()["strip.connect"] }));
    expect(await screen.findByLabelText(dictionaries.en.settings.connection.keyLabel)).toBeInTheDocument(); // step 1's key form
    await userEvent.click(screen.getByRole("button", { name: O()["garmin.later"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["fn.next"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.without"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(fetch.calls()).not.toContain("PUT /api/garmin/key");
    expect(fetch.calls()).not.toContain("POST /api/sync");
  });

  it("Nee: Zonder Garmin, Verder zonder Garmin, Functies without a strip, Zonder coach verder", async () => {
    const fetch = serve(world({ ...unanswered() }));
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: O()["welcome.start"] }));
    await userEvent.click(await screen.findByRole("radio", { name: O()["garmin.no"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["nogarmin.next"] }));
    expect(await screen.findByText(O()["fn.lede.noGarmin"])).toBeInTheDocument();
    expect(screen.queryByText(O()["strip.noKey"])).not.toBeInTheDocument(); // NONE: no strip at all
    await userEvent.click(screen.getByRole("button", { name: O()["fn.next"] }));
    await userEvent.click(await screen.findByRole("button", { name: O()["coach.without"] }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/"));
    expect(fetch.calls()).not.toContain("GET /api/sync/status"); // nothing is fetched for NONE
    expect(writes(fetch).at(-1)).toBe('POST /api/onboarding/finish {"via":"DONE"}');
  });
});

describe("the flow's strip while it reads the sync status", () => {
  it("is polled again while the first sync is active (the existing read, 5 s)", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      let daysIn = 5;
      const status = () => json({ enabled: true, disabledReason: null, running: true, lastRun: null, streams: [], backfill: { daysPlanned: 180, daysIn, daysWithData: 5, normalNeeds: 14, complete: false, active: true } });
      await page({ "GET /api/onboarding": onboarding("FUNCTIONS"), "GET /api/functions": json(connected()), "GET /api/sync/status": () => status(), "GET /api/coach/profile": json(profile()) });
      expect(await screen.findByText(/Fetching · 5 of 180 days/)).toBeInTheDocument();
      daysIn = 98;
      await act(async () => void (await vi.advanceTimersByTimeAsync(5100)));
      expect(await screen.findByText(/Fetching · 98 of 180 days/)).toBeInTheDocument();
    } finally {
      vi.useRealTimers();
    }
  });

  it("a Garmin the person cannot reach: a PENDING functions view needs no sync-status read", async () => {
    const fetch = await page({ "GET /api/onboarding": onboarding("FUNCTIONS"), "GET /api/functions": json(functionsPending()), "GET /api/coach/profile": json(profile()) });
    await screen.findByText(O()["strip.noKey"]);
    expect(fetch.calls()).not.toContain("GET /api/sync/status");
  });
});
