// O5 fix round W6-W8, W11 (PasswordForm) and the W13 style rules: step 3 actions order, focus after an accepted key and
// after "Zet aan", step 3 resuming on a coach that is already on, the redirect after the password page.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { PasswordForm } from "@/components/auth/PasswordForm";
import { Welkom } from "@/components/onboarding/Welkom";
import type { FunctionsView } from "@/lib/api";
import { nav } from "@/lib/authRedirect";
import { dictionaries } from "@/lib/i18n";
import { functionsAllOn, functionsEvidence, functionsPending } from "../functions/fixtures";
import { connection, json, profile, serve, type Routes } from "../week/fixtures";

const router = vi.hoisted(() => ({ push: vi.fn(), replace: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router, usePathname: () => "/welkom", useSearchParams: () => new URLSearchParams("next=%2Fweek") }));

const O = dictionaries.en.onboarding.words;
const W = dictionaries.en.week.words;
const view = (step: string, show = true) => json({ show, step, completedAt: null, completedVia: null });
const step = (s: string, fns: FunctionsView, extra: Routes = {}) =>
  serve({
    "GET /api/onboarding": view(s),
    "GET /api/functions": json(fns),
    "GET /api/coach/connection": json(connection()),
    "GET /api/coach/profile": json(profile({ enabled: false })),
    "GET /api/sync/status": json({ enabled: true, disabledReason: null, running: false, lastRun: null, streams: [], backfill: null }),
    ...extra,
  });

describe("W6 step 3: Primary first, then the Plain button, in the flow's actions row", () => {
  it("the consent card's DOM order is Turn on, then Continue without the coach, inside .ob-actions", async () => {
    step("COACH", functionsAllOn({ coach: { on: false } }));
    render(<Welkom />);
    const turnOn = await screen.findByRole("button", { name: W["optin.confirm"] });
    const row = turnOn.closest(".ob-actions") as HTMLElement;
    expect(row).not.toBeNull();
    const buttons = within(row).getAllByRole("button").map((b) => b.textContent);
    expect(buttons).toEqual([W["optin.confirm"], O["coach.without"]]);
    expect(turnOn).toHaveClass("ob-primary");
    expect(document.querySelector(".ch-optin-row")).toBeNull();
  });
});

describe("W7 focus never falls to the body", () => {
  it("after an accepted key the focus is on Continue", async () => {
    step("GARMIN", functionsPending(), { "PUT /api/garmin/key": json({}), "POST /api/sync": new Response(null, { status: 202 }) });
    render(<Welkom />);
    await userEvent.type(await screen.findByLabelText(dictionaries.en.settings.connection.keyLabel), "FAKE-KEY");
    await userEvent.click(screen.getByRole("button", { name: O["garmin.connect"] }));
    const next = await screen.findByRole("button", { name: O["garmin.next"] });
    await waitFor(() => expect(document.activeElement).toBe(next));
  });

  it("after Turn on the focus is on Get to know the coach", async () => {
    step("COACH", functionsAllOn({ coach: { on: false } }), { "PUT /api/coach/profile": json(profile({ enabled: true })) });
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: W["optin.confirm"] }));
    const meet = await screen.findByRole("button", { name: O["coach.meet"] });
    await waitFor(() => expect(document.activeElement).toBe(meet));
  });
});

describe("W8 step 3 starts from the server's coach switch", () => {
  it("a coach that is already on resumes at the result line and Get to know, without the consent card", async () => {
    step("COACH", functionsAllOn({ coach: { on: true } }));
    render(<Welkom />);
    expect(await screen.findByRole("button", { name: O["coach.meet"] })).toBeInTheDocument();
    expect(screen.getByText(W["coach.onDone"])).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: W["optin.confirm"] })).not.toBeInTheDocument();
    expect(document.activeElement).toHaveProperty("tagName", "H1"); // resuming does not steal focus from the heading
  });

  it("a coach that is off shows the consent card", async () => {
    step("COACH", functionsEvidence());
    render(<Welkom />);
    expect(await screen.findByRole("button", { name: W["optin.confirm"] })).toBeInTheDocument();
  });
});

describe("W11 the password page leads to the flow", () => {
  const submit = async (onboarding: Response) => {
    const to = vi.spyOn(nav, "to").mockImplementation(() => undefined);
    serve({ "GET /api/auth/session": json({ authEnabled: true, user: { username: "sam", role: "USER", mustChangePassword: true } }), "PUT /api/auth/password": new Response(null, { status: 204 }), "GET /api/onboarding": onboarding });
    render(<PasswordForm />);
    const p = dictionaries.en.admin.password;
    for (const label of [p.current, p.new, p.repeat]) await userEvent.type(screen.getByLabelText(label), "a long enough password");
    await userEvent.click(screen.getByRole("button", { name: dictionaries.en.auth.account.submit }));
    return to;
  };

  it("goes to /welkom when the server says show", async () => {
    const to = await submit(view("WELCOME"));
    await waitFor(() => expect(to).toHaveBeenCalledWith("/welkom"));
    to.mockRestore();
  });

  it("goes to next when it does not", async () => {
    const to = await submit(view("COACH", false));
    await waitFor(() => expect(to).toHaveBeenCalledWith("/week"));
    to.mockRestore();
  });
});

describe("W13 style rules of the flow", () => {
  const css = readFileSync(resolve(__dirname, "../../components/onboarding/onboarding.css"), "utf8");
  it("the step-3 consent card has no raised panel, the key labels sit flush, Terug is ink 600", () => {
    expect(css).toMatch(/\.ob-flow \.ch-optin-flow \{[^}]*background: none;[^}]*padding: 0;/);
    expect(css).toMatch(/\.ob-form \.cs-field > label[^{]*\{ padding-left: 0; \}/);
    expect(css).toMatch(/\.ob-back \{[^}]*color: var\(--ink\);[^}]*font-weight: 600;/);
    expect(css).toMatch(/\.ob-foot\.ob-ink2 \{ color: var\(--ink2\); \}/);
  });

  it("welcome.lede is body ink and welcome.time is foot ink2", async () => {
    step("WELCOME", functionsPending());
    render(<Welkom />);
    expect((await screen.findByText(O["welcome.lede"])).className).toContain("ob-ink");
    expect(screen.getByText(O["welcome.time"]).className).toContain("ob-ink2");
  });
});
