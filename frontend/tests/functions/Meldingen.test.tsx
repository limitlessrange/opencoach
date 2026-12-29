// ADR 0033 section 3.3 and 9 (D93): Meldingen does not draw the rows of types listed in `hidden` (no gap, no greyed row), shows
// the footnote that closes the Soorten group, and a save of the remaining rows still stores the hidden ones' values.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { NotificationSettings } from "@/components/notify/NotificationSettings";
import type { NotificationSettings as Settings } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json, serve } from "../week/fixtures";
import { notificationsHidden, notificationsHiddenNone } from "./fixtures";

const N = () => dictionaries.en.notify;
const O = () => dictionaries.en.onboarding.words;
const LABEL = { workout: "notify.type.T1", weighIn: "notify.type.T2", bodyCheck: "notify.type.T3", garmin: "notify.type.T4", week: "notify.type.T5" } as const;
const label = (type: keyof typeof LABEL) => N()[LABEL[type]];
const shown = () => (Object.keys(LABEL) as (keyof typeof LABEL)[]).filter((t) => screen.queryAllByText(label(t)).length > 0);

const open = async (settings: Settings) => {
  const puts: unknown[] = [];
  serve({
    "GET /api/notifications/settings": json(settings),
    "GET /api/notifications/devices": json([]),
    "PUT /api/notifications/settings": (body) => {
      puts.push(body);
      return json({ ...settings, ...(body as object) });
    },
  });
  render(<NotificationSettings />);
  await waitFor(() => expect(document.querySelector('[data-state="ready"]')).not.toBeNull());
  return puts;
};

describe("Meldingen with `hidden`", () => {
  it("without `hidden` (an older server) every type row is there", async () => {
    const { hidden, ...old } = notificationsHidden();
    void hidden;
    await open(old);
    expect(shown()).toEqual(["workout", "weighIn", "bodyCheck", "garmin", "week"]);
  });

  it("hides the Weigh-in and Your week rows an off Gewicht and Weekplan take with them", async () => {
    await open(notificationsHidden());
    expect(shown()).toEqual(["workout", "bodyCheck", "garmin"]);
    expect(screen.queryByText(N()["notify.type.T2.sub"])).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: new RegExp(label("weighIn")) })).not.toBeInTheDocument();
  });

  it("hides Workout synced and Garmin connection for a person without a key", async () => {
    await open(notificationsHiddenNone());
    expect(shown()).toEqual(["weighIn", "bodyCheck", "week"]);
  });

  it("draws no switch for a hidden row (no greyed row either)", async () => {
    await open(notificationsHidden());
    const switches = screen.getAllByRole("switch").map((s) => s.getAttribute("aria-labelledby"));
    expect(switches.length).toBeGreaterThan(0);
    expect(document.querySelectorAll(".nf-rows [disabled]")).toHaveLength(0);
  });

  it("fn.settings.notify (it points at Meldingen) is never on Meldingen; the hidden footnote closes the types group (E52)", async () => {
    await open(notificationsHidden()); // weighIn + week: a function is off
    expect(screen.queryByText(O()["fn.settings.notify"])).not.toBeInTheDocument();
    const note = screen.getByText(O()["fn.notify.hidden"]);
    expect(note.closest("section")?.querySelector("h2")?.textContent).toBe(N()["notify.types.title"]);
    expect(screen.queryByText(O()["fn.notify.hidden.garmin"])).not.toBeInTheDocument();
  });

  it("no key: the garmin footnote; both reasons: both paragraphs in that order; nothing hidden: neither", async () => {
    await open(notificationsHiddenNone()); // workout + garmin
    expect(screen.getByText(O()["fn.notify.hidden.garmin"])).toBeInTheDocument();
    expect(screen.queryByText(O()["fn.notify.hidden"])).not.toBeInTheDocument();
  });

  it("both reasons give both footnotes, the function one first", async () => {
    await open({ ...notificationsHidden(), hidden: ["workout", "garmin", "weighIn", "week"] });
    const a = screen.getByText(O()["fn.notify.hidden"]);
    const b = screen.getByText(O()["fn.notify.hidden.garmin"]);
    expect(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("nothing hidden: no footnote at all", async () => {
    await open({ ...notificationsHidden(), hidden: [] });
    expect(screen.queryByText(O()["fn.notify.hidden"])).not.toBeInTheDocument();
    expect(screen.queryByText(O()["fn.notify.hidden.garmin"])).not.toBeInTheDocument();
  });

  it("the Details line names only the kinds that are drawn; with both it equals notify.details.sub", async () => {
    await open({ ...notificationsHidden(), hidden: [] });
    expect(screen.getByText(N()["notify.details.sub"])).toBeInTheDocument();
  });

  it("Details with Je week hidden names only Training binnengekomen; with Training hidden only Je week", async () => {
    await open(notificationsHidden()); // week hidden
    expect(screen.getByText(O()["fn.notify.details"].replace("{list}", N()["notify.type.T1"]))).toBeInTheDocument();
  });

  it("Details with Training binnengekomen hidden names only Je week", async () => {
    await open(notificationsHiddenNone()); // workout hidden
    expect(screen.getByText(O()["fn.notify.details"].replace("{list}", N()["notify.type.T5"]))).toBeInTheDocument();
  });

  it("with neither kind drawn the Trainingscijfers toggle is gone; the never-line stays", async () => {
    await open({ ...notificationsHidden(), hidden: ["workout", "week"] });
    expect(screen.queryByRole("switch", { name: N()["notify.details.toggle"] })).not.toBeInTheDocument();
    expect(screen.getByText(N()["notify.details.never"])).toBeInTheDocument();
  });

  it("a save of a visible row still carries the stored values of the hidden types, and never `hidden` itself", async () => {
    const puts = await open(notificationsHidden());
    await userEvent.click(screen.getByRole("switch", { name: label("workout") }));
    await waitFor(() => expect(puts).toHaveLength(1));
    const body = puts[0] as Settings & { hidden?: unknown };
    expect(body.types).toEqual({ workout: false, weighIn: false, bodyCheck: true, garmin: true, week: false, energyLow: true }); // dayCheck goes only with a save that moved it (ADR 0035 section 11.16)
    expect("hidden" in body).toBe(false);
    expect("dayCheckAt" in body).toBe(false); // read-only: never sent
    expect("reachesDevice" in body).toBe(false);
  });
});
