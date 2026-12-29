// ADR 0051 H6 and 8.1 (the setup question of the step Functies, look a): placed under the switches before the weight question, only while
// Weekplan is on and the server knows `planning`; a tap saves at once; the line under the buttons keeps its height; the answer is the store's.
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { FunctionsStep } from "@/components/onboarding/FunctionsStep";
import { refreshFunctions, useFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { json, problem } from "../week/fixtures";
import { askView, noView, server, weekOffView, withoutPlanning, withPlanning, writes, yesView } from "./harness";

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn() }), usePathname: () => "/", useSearchParams: () => new URLSearchParams() }));

const P = () => dictionaries.en.planning.words;
const O = () => dictionaries.en.onboarding.words;
const user = () => userEvent.setup();

function Step() {
  const { view } = useFunctions();
  return view ? <FunctionsStep view={view} onNext={() => {}} busy={false} /> : null;
}
const profile = { "GET /api/coach/profile": json({ enabled: false, weightDirection: null }) };
async function open(view = askView(), over = {}) {
  const s = server(view, { ...profile, ...over });
  render(<Step />);
  await act(async () => {
    await refreshFunctions();
  });
  return s;
}
const yes = () => screen.getByRole("radio", { name: P()["planning.yes"] });
const no = () => screen.getByRole("radio", { name: P()["planning.no"] });
const line = () => document.querySelector(".pl-setup-line") as HTMLElement;

beforeEach(() => localStorage.clear());

describe("where it stands", () => {
  it("under the switches and before the weight question, with 'Mag later.' until answered", async () => {
    const ask = askView();
    await open({ ...ask, food: { on: true, why: null } });
    const q = screen.getByRole("heading", { name: P()["planning.question"] });
    const switches = document.querySelector(".fn-panel") as HTMLElement;
    const weightQ = screen.getByRole("heading", { name: O()["fn.dir.title"] });
    expect(switches.compareDocumentPosition(q) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(q.compareDocumentPosition(weightQ) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(line()).toHaveTextContent(O()["fn.dir.later"]);
    expect(yes()).not.toBeChecked();
    expect(no()).not.toBeChecked();
  });

  it("the line keeps two lines of height in the CSS, so 'Verder' does not jump", () => {
    const css = readFileSync(resolve(__dirname, "../../components/planning/planning.css"), "utf8");
    expect(css).toMatch(/\.pl-setup-line\s*\{[^}]*min-height:\s*max\(2\.8em/);
  });

  it("a server without `planning` (older): no question", async () => {
    await open(withoutPlanning(askView()));
    expect(screen.queryByRole("heading", { name: P()["planning.question"] })).toBeNull();
  });

  it("with Weekplan off: no question (the answer is kept on the server)", async () => {
    await open(weekOffView());
    expect(screen.queryByRole("heading", { name: P()["planning.question"] })).toBeNull();
  });

  it("a stored answer is chosen when the step is opened again", async () => {
    await open(yesView());
    expect(yes()).toBeChecked();
    expect(line()).toHaveTextContent(P()["planning.setup.yes"]);
    expect(no()).not.toBeChecked();
  });

  it("a stored 'no' is chosen too", async () => {
    await open(noView());
    expect(no()).toBeChecked();
    expect(line()).toHaveTextContent(P()["planning.setup.no"]);
  });
});

describe("a tap", () => {
  it("saves at once and the line says what comes", async () => {
    const s = await open();
    await user().click(yes());
    await waitFor(() => expect(yes()).toBeChecked());
    expect(writes(s.state)).toEqual(['/api/functions/planning {"on":true}']);
    expect(line()).toHaveTextContent(P()["planning.setup.yes"]);
  });

  it("while the save runs the tapped half looks chosen but the line says nothing (its height stays); the server's answer brings the line", async () => {
    let release: (r: Response) => void = () => undefined;
    await open(askView(), { "PUT /api/functions/planning": () => new Promise<Response>((r) => (release = r)) });
    await user().click(yes());
    expect(yes()).toBeChecked();
    expect(line().textContent).toBe("");
    expect(screen.queryByText(P()["planning.setup.yes"])).toBeNull();
    expect(screen.queryByText(O()["fn.dir.later"])).toBeNull();
    await act(async () => release(json(withPlanning(askView(), { on: true, chosen: true, ask: false }))));
    await waitFor(() => expect(line()).toHaveTextContent(P()["planning.setup.yes"]));
  });

  it("'no' saves {on:false}", async () => {
    const s = await open();
    await user().click(no());
    await waitFor(() => expect(no()).toBeChecked());
    expect(writes(s.state)).toEqual(['/api/functions/planning {"on":false}']);
    expect(line()).toHaveTextContent(P()["planning.setup.no"]);
  });

  it("no tap, nothing written", async () => {
    const s = await open();
    expect(writes(s.state)).toEqual([]);
  });

  it("failed: the line says so with 'Opnieuw'; the focus goes to the answer and the retry saves", async () => {
    let fail = true;
    const s = await open(askView(), {
      "PUT /api/functions/planning": (body: unknown) => {
        if (fail) return problem(500, "INTERNAL_ERROR");
        return json(withPlanning(askView(), { on: (body as { on: boolean }).on, chosen: true, ask: false }));
      },
    });
    await user().click(yes());
    const retry = await screen.findByRole("button", { name: O()["fn.retry"] });
    expect(line()).toHaveTextContent(O()["fn.saveFailed"]);
    fail = false;
    await user().click(retry);
    await waitFor(() => expect(line()).toHaveTextContent(P()["planning.setup.yes"]));
    expect(screen.queryByRole("button", { name: O()["fn.retry"] })).toBeNull();
    expect(document.activeElement).toBe(yes());
    void s;
  });

  it("failed: the line takes the failed class (15/560 ink, design S4); the ordinary line does not have it", async () => {
    await open(askView(), { "PUT /api/functions/planning": () => problem(500, "INTERNAL_ERROR") });
    expect(line()).not.toHaveClass("pl-setup-fail");
    await user().click(yes());
    await screen.findByRole("button", { name: O()["fn.retry"] });
    expect(line()).toHaveClass("pl-setup-line", "pl-setup-fail");
  });

  it("the CSS: the failed line is 560/ink and comes after .pl-setup-line; the line is as high as the Opnieuw button (S4); the next question is 24 below (S5)", () => {
    const css = readFileSync(resolve(__dirname, "../../components/planning/planning.css"), "utf8");
    expect(css).toMatch(/\.pl-setup-line\s*\{[^}]*min-height:\s*max\(2\.8em,\s*var\(--tap-min\)\)/);
    expect(css).toMatch(/\.pl-setup-fail\s*\{[^}]*font-weight:\s*560;[^}]*color:\s*var\(--ink\)/);
    expect(css.indexOf(".pl-setup-fail")).toBeGreaterThan(css.indexOf(".pl-setup-line {"));
    expect(css).toMatch(/\.pl-setup \+ \.ob-dir\s*\{\s*margin-top:\s*var\(--sp-2\)/);
  });

  it("the CSS: two buttons under each other have the same width; English stacks one step earlier, as its labels are longer (S1)", () => {
    const css = readFileSync(resolve(__dirname, "../../components/planning/planning.css"), "utf8");
    expect(css).toMatch(/@media \(max-width: 21\.9rem\)\s*\{\s*\.pl-btn\s*\{\s*flex:\s*1 1 100%/);
    expect(css).toMatch(/@media \(max-width: 25rem\)\s*\{\s*html\[data-display="large"\] \.pl-btn\s*\{\s*flex:\s*1 1 100%/);
    expect(css).toMatch(/@media \(max-width: 24rem\)\s*\{\s*html\[lang="en"\] \.pl-btn\s*\{\s*flex:\s*1 1 100%/);
    expect(css).toMatch(/\.pl-chosen\s*\{[^}]*box-shadow:\s*inset 0 0 0 1px var\(--ink\)/);
  });

  it("the newest tap wins: yes then no ends on no", async () => {
    const s = await open();
    const u = user();
    await u.click(yes());
    await u.click(no());
    await waitFor(() => expect(no()).toBeChecked());
    expect(writes(s.state)).toEqual(['/api/functions/planning {"on":true}', '/api/functions/planning {"on":false}']);
  });
});
