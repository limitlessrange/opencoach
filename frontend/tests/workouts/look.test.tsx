import { readFileSync } from "node:fs";
import { join } from "node:path";
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";
import { workoutDetail } from "../fixtures/workouts";

// The loading state already has an h1: wait for the data (main[data-state="ready"]), not for any heading.
const ready = () => waitFor(() => expect(document.querySelector('main[data-state="ready"]')).not.toBeNull());

// Design guards for the workout views (system.md sections 4 and 5). jsdom does no layout; these pin the rules.
const read = (p: string) => readFileSync(join(__dirname, "../..", p), "utf8");
const css = read("components/workouts/workout-detail.css");
const listCss = read("components/workouts/workout-list.css");
const ui = read("app/ui.css");

describe("workout views look", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("paints time in zones as the v2 ramp: Z1–Z3 in ink3, Z4–Z5 in the heart-rate hue, never a verdict word colour", () => {
    expect(css).toMatch(/\.ui-zones \.ui-track i\[data-z="1"\], \.ui-zones \.ui-track i\[data-z="2"\], \.ui-zones \.ui-track i\[data-z="3"\] \{ background: var\(--ink3\); \}/);
    expect(css).toMatch(/\.ui-zones \.ui-track i\[data-z="4"\], \.ui-zones \.ui-track i\[data-z="5"\] \{ background: var\(--rhr\); \}/);
    // Readiness band words are ink: a word carries the band, never a colour (v2 §1.4).
    expect(css).toMatch(/\.wd-band \{[^}]*color: var\(--ink\)/);
    expect(ui).not.toMatch(/\.ui-zones/);
  });

  it("makes each list row one ≥ 48 px link with fixed stat columns, and wraps the filter chips at 360", () => {
    expect(listCss).toMatch(/\.wl\.ui-wlist li a \{[^}]*min-height: 3\.5rem/);
    expect(listCss).toMatch(/\.ui-wl-head, \.ui-wlist li a \{ display: grid; grid-template-columns: minmax\(0, 1fr\) 4\.5rem 3\.5rem/);
    // the type filters use the one shared Verloop chip style (ADR 0028 item 10)
    expect(ui).toMatch(/\.ui-fchips \{ display: flex; flex-wrap: wrap;/);
    expect(ui).toMatch(/\.ui-fchips > button \{[^}]*min-height: max\(34px, var\(--tap-min\)\)/);
  });

  it("sets the heart rate chart labels as HTML text, not SVG text that shrinks with the chart", async () => {
    vi.stubGlobal("fetch", vi.fn(() => new Promise((r) => setTimeout(() => r(new Response(JSON.stringify(workoutDetail))), 40))));
    render(<WorkoutDetailView id="1" />);
    const img = await screen.findByRole("img", { name: /Heart rate over/ });
    expect(img.querySelector("text")).toBeNull();
    expect(img.getAttribute("preserveAspectRatio")).toBe("none");
    expect(document.querySelector(".hrZoneLabels")?.textContent).toContain("Z3 137");
  });

  it("puts the overlap notes with their morning, before the recovery numbers", async () => {
    vi.stubGlobal("fetch", vi.fn(() => new Promise((r) => setTimeout(() => r(new Response(JSON.stringify(workoutDetail))), 40))));
    render(<WorkoutDetailView id="1" />);
    await ready();
    const notes = document.querySelector(".overlapNotes") as HTMLElement;
    const numbers = document.querySelector(".wd-numbers") as HTMLElement;
    expect(notes.compareDocumentPosition(numbers) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("keeps sections in visual order: summary, mornings, effort, comparison", async () => {
    vi.stubGlobal("fetch", vi.fn(() => new Promise((r) => setTimeout(() => r(new Response(JSON.stringify(workoutDetail))), 40))));
    render(<WorkoutDetailView id="1" />);
    await ready();
    const order = [...document.querySelectorAll("main section[class*=wd-]")].filter((s) => !s.parentElement?.closest("section")).map((s) => s.className.split(" ").find((c) => c.startsWith("wd-")));
    expect(order).toEqual(["wd-summary", "wd-after", "wd-effort", "wd-compare"]);
  });
});
