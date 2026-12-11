// ADR 0034 section 1.1: /energie says "Energie staat uit" only when the server has answered that Energie is off, never while
// the functions are loading or when the read failed (the store's default for Energie is off).
import { act, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/ui/AppShell";
import { dictionaries } from "@/lib/i18n";
import { json, problem, serve } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie" }));

const hiddenText = () => dictionaries.en.energy.words["fn.hidden.energy"];
const shell = () =>
  render(
    <AppShell>
      <main>energy page</main>
    </AppShell>,
  );

describe("/energie while the functions are not known", () => {
  it("with no cookies and a deferred functions read it does not show the off message", async () => {
    let release: (r: Response) => void = () => undefined;
    serve({ "GET /api/functions": () => new Promise<Response>((r) => (release = r)) as never });
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => (path === "/api/functions" ? new Promise<Response>((r) => (release = r)) : Promise.resolve(json({ code: "NOT_MOCKED" }, 404)))),
    );
    shell();
    await act(async () => undefined);
    expect(screen.queryByText(hiddenText())).not.toBeInTheDocument();
    expect(screen.getByText("energy page")).toBeInTheDocument();
    release(json(functionsAllOn()));
    expect(await screen.findByText(hiddenText())).toBeInTheDocument(); // the answer says off: now it is hidden
  });

  it("a failed functions read does not hide /energie either", async () => {
    const fetch = serve({ "GET /api/functions": problem(500, "X") });
    shell();
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/functions"));
    await act(async () => undefined);
    expect(screen.queryByText(hiddenText())).not.toBeInTheDocument();
  });

  it("an answer with Energie on shows the page", async () => {
    serve({ "GET /api/functions": json(functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5 })) });
    shell();
    await waitFor(() => expect(document.querySelector('nav a[href="/energie"]')).not.toBeNull());
    expect(screen.queryByText(hiddenText())).not.toBeInTheDocument();
  });
});
