// ADR 0022 F32 / D96: "Laat de coach schatten" in the editor of a QUICK or ESTIMATE item with an unknown macro fills only
// the empty fields the coach supplied, never a field typed in since the editor opened; nothing is stored until Opslaan.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { setActiveLang } from "@/lib/i18n";
import { day, entry, json, problem, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const LINK = "Laat de coach schatten";
const ESTIMATE = "POST /api/food/entries/90/estimate-macros";
// the owner's shape: a QUICK coffee with protein null, an ESTIMATE lunch item with protein null, an OFF item with protein null
const coffee = entry({ id: 90, slot: "BREAKFAST", source: "QUICK", name: "Koffie met melk", brand: null, amount: 1, unit: "serving", kcal: 40, proteinG: null, carbsG: 5, fatG: 1, productCode: null, per100: null });
const lunch = entry({ id: 91, slot: "LUNCH", source: "ESTIMATE", name: "Boterham met kaas", brand: null, amount: 2, unit: "serving", kcal: 420, proteinG: null, carbsG: null, fatG: null, productCode: null, per100: null });
const known = entry({ id: 92, slot: "LUNCH", source: "QUICK", name: "Appel", brand: null, amount: 1, unit: "serving", kcal: 80, proteinG: 0.4, carbsG: 20, fatG: 0.2, productCode: null, per100: null });
const off = entry({ id: 93, slot: "LUNCH", source: "OFF", name: "Skyr", amount: 150, unit: "g", kcal: 90, proteinG: null, carbsG: 6, fatG: 0 });
const nameless = entry({ id: 94, slot: "LUNCH", source: "QUICK", name: "  ", brand: null, amount: 1, unit: "serving", kcal: 50, proteinG: null, carbsG: 5, fatG: 1, productCode: null, per100: null });
const FILL = { proteinG: 2.4, carbsG: 5, fatG: 1, alcoholG: null, filled: ["proteinG"] };

const coachOn: Routes = {
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
};
const page = (extra: Routes = {}, entries = [coffee, lunch, known, off, nameless]): Routes => ({ ...coachOn, "GET /api/food": json(day({ entries })), ...extra });
const open = async (name: RegExp) => {
  await screen.findByRole("heading", { level: 1 });
  await userEvent.click(screen.getByRole("button", { name }));
};
const patches = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PATCH").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const protein = () => screen.getByLabelText("Eiwit (g)");

describe("the editor link (F32.5)", () => {
  it("the link shows only for an eligible entry with describing available", async () => {
    serve(page());
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    for (const [name, shows] of [[/^Koffie met melk/, true], [/^Boterham met kaas/, true], [/^Appel/, false], [/^Skyr/, false]] as const) {
      await userEvent.click(screen.getByRole("button", { name }));
      if (shows) await screen.findByRole("button", { name: LINK });
      else await new Promise((r) => setTimeout(r, 10));
      expect(screen.queryByRole("button", { name: LINK }) !== null).toBe(shows);
      await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    }
  });

  it("a nameless ESTIMATE entry has no link either (F32.3)", async () => {
    serve(page({}, [{ ...lunch, name: "  " }]));
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(container.querySelector(".fd-entrybtn") as HTMLElement);
    await screen.findByLabelText("Eiwit (g)");
    await new Promise((r) => setTimeout(r, 10));
    expect(screen.queryByRole("button", { name: LINK })).toBeNull();
  });

  it("a nameless QUICK entry has no link, and neither does any entry while the coach is off", async () => {
    serve(page({}, [nameless]));
    const { unmount } = render(<FoodView />);
    await open(/^Snel ingevoerd/);
    await new Promise((r) => setTimeout(r, 10));
    expect(screen.queryByRole("button", { name: LINK })).toBeNull();
    unmount();
    serve({ ...page({}, [coffee]), "GET /api/coach/profile": json({ enabled: false, intakeDone: true }) });
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await new Promise((r) => setTimeout(r, 10));
    expect(screen.queryByRole("button", { name: LINK })).toBeNull();
  });
});

describe("the fill (F32.5, F32.6)", () => {
  it("a tap fills only the empty fields named in filled and shows the estimated line; nothing is stored until Opslaan", async () => {
    const fetch = serve(page({ [ESTIMATE]: json(FILL), "PATCH /api/food/entries/90": json({ ...coffee, proteinG: 2.4 }) }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    expect(protein()).toHaveValue("");
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await waitFor(() => expect(protein()).toHaveValue("2,4"));
    expect(screen.getByLabelText("Koolhydraten (g)")).toHaveValue("5");
    expect(screen.getByText("De coach vulde aan wat ontbrak. Kijk het na en sla op.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: LINK })).toBeNull();
    expect(JSON.parse(String((fetch.mock.calls.find((c) => String(c[0]).endsWith("estimate-macros"))?.[1] as RequestInit).body))).toEqual({ language: "nl" });
    expect(patches(fetch)).toEqual([]);
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patches(fetch)).toHaveLength(1));
    expect(patches(fetch)[0]).toMatchObject({ kcal: 40, proteinG: 2.4, carbsG: 5, fatG: 1 });
  });

  it("a field typed in before the answer keeps the typed value", async () => {
    const base = serve(page());
    let answer: (r: Response) => void = () => undefined;
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.endsWith("estimate-macros") ? new Promise<Response>((res) => (answer = res)) : base(path, init)));
    render(<FoodView />);
    await open(/^Boterham met kaas/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    expect(screen.getByRole("button", { name: "De coach schat in…" })).toHaveAttribute("aria-disabled", "true");
    await userEvent.type(protein(), "30");
    answer(json({ proteinG: 17, carbsG: 55, fatG: 12, alcoholG: null, filled: ["proteinG", "carbsG", "fatG"] }));
    await waitFor(() => expect(screen.getByLabelText("Koolhydraten (g)")).toHaveValue("55"));
    expect(protein()).toHaveValue("30");
    expect(screen.getByLabelText("Vet (g)")).toHaveValue("12");
  });

  it("an alcohol value from the coach shows the alcohol field", async () => {
    serve(page({ [ESTIMATE]: json({ proteinG: 1.6, carbsG: 17.9, fatG: 0, alcoholG: 19.8, filled: ["proteinG", "carbsG", "fatG", "alcoholG"] }) }, [{ ...coffee, name: "Pils", kcal: 215, carbsG: null, fatG: null }]));
    render(<FoodView />);
    await open(/^Pils/);
    expect(screen.queryByLabelText("Alcohol (g)")).toBeNull();
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await waitFor(() => expect(screen.getByLabelText("Alcohol (g)")).toHaveValue("19,8"));
  });

  it("Annuleren after a fill leaves the entry unchanged: no PATCH, and the editor opens on the old values", async () => {
    const fetch = serve(page({ [ESTIMATE]: json(FILL) }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await waitFor(() => expect(protein()).toHaveValue("2,4"));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(patches(fetch)).toEqual([]);
    await userEvent.click(screen.getByRole("button", { name: /^Koffie met melk/ }));
    expect(protein()).toHaveValue("");
    expect(await screen.findByRole("button", { name: LINK })).toBeInTheDocument();
  });
});

describe("focus (F33.1)", () => {
  // the answer is held back until `answer()`
  const gated = (routes: Routes) => {
    const base = serve(page(routes));
    let answer: (r: Response) => void = () => undefined;
    vi.stubGlobal("fetch", (path: string, init?: RequestInit) => (path.endsWith("estimate-macros") ? new Promise<Response>((res) => (answer = res)) : base(path, init)));
    return (r: Response) => answer(r);
  };

  it("the link keeps focus while busy, ignores a second tap, and the busy text is a polite live region", async () => {
    const answer = gated({});
    render(<FoodView />);
    await open(/^Koffie met melk/);
    const link = await screen.findByRole("button", { name: LINK });
    await userEvent.click(link);
    const busy = screen.getByRole("button", { name: "De coach schat in…" });
    expect(busy).toBe(link);
    expect(busy).toHaveFocus();
    expect(busy.querySelector("[aria-live=polite]")).toHaveTextContent("De coach schat in…");
    await userEvent.click(busy);
    answer(json(FILL));
    await waitFor(() => expect(protein()).toHaveValue("2,4"));
  });

  it("after a fill focus is on the first filled field that was not typed in", async () => {
    const answer = gated({});
    render(<FoodView />);
    await open(/^Boterham met kaas/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await userEvent.type(protein(), "30"); // typed meanwhile: focus is not stolen back to it, the first untyped field gets it
    answer(json({ proteinG: 17, carbsG: 55, fatG: 12, alcoholG: null, filled: ["proteinG", "carbsG", "fatG"] }));
    await waitFor(() => expect(screen.getByLabelText("Koolhydraten (g)")).toHaveFocus());
  });

  it("after a fill without typing, focus is on the first field named in filled (protein)", async () => {
    serve(page({ [ESTIMATE]: json(FILL) }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await waitFor(() => expect(protein()).toHaveFocus());
  });

  it("after an error that keeps the link focus stays on it", async () => {
    serve(page({ [ESTIMATE]: problem(502, "ESTIMATE_FAILED") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await screen.findByRole("alert");
    expect(screen.getByRole("button", { name: LINK })).toHaveFocus();
  });

  it("after an error that removes the link focus is on the error line", async () => {
    serve(page({ [ESTIMATE]: problem(422, "MACROS_NOT_ESTIMATED") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    const line = await screen.findByText(/^De coach kon dit niet goed schatten\./);
    await waitFor(() => expect(line).toHaveFocus());
    expect(line).not.toHaveAttribute("role"); // read by the focus, not a second time as an alert (#191)
  });
});

describe("errors (F32.5)", () => {
  it("a failed estimate in the editor shows \"De coach kon dit nu niet schatten. Probeer het opnieuw.\", keeps the fields and the link", async () => {
    serve(page({ [ESTIMATE]: problem(502, "ESTIMATE_FAILED") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.type(protein(), "2");
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    expect(await screen.findByRole("alert")).toHaveTextContent("De coach kon dit nu niet schatten. Probeer het opnieuw.");
    expect(document.body.textContent).not.toContain("beschrijf het anders");
    expect(protein()).toHaveValue("2");
    expect(screen.getByRole("button", { name: LINK })).toBeEnabled();
  });

  it("a refused fill shows its words and removes the link; the fields stay", async () => {
    serve(page({ [ESTIMATE]: problem(422, "MACROS_NOT_ESTIMATED") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    expect(await screen.findByText("De coach kon dit niet goed schatten. Vul het zelf in als je het weet.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: LINK })).toBeNull();
    expect(protein()).toHaveValue("");
  });

  it("MODEL_BUSY shows the model-busy words and keeps the link for a retry (F32.5 b)", async () => {
    serve(page({ [ESTIMATE]: problem(503, "MODEL_BUSY") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    expect(await screen.findByRole("alert")).toHaveTextContent(/^Het taalmodel is even overbelast\./);
    expect(screen.getByRole("button", { name: LINK })).toBeEnabled();
    expect(protein()).toHaveValue("");
  });

  it("a code the client does not know, a 5xx without a code and a network failure keep the link with the estimate-failed words (F32.5 a)", async () => {
    for (const answer of [problem(418, "SOMETHING_NEW"), new Response(null, { status: 500 }), new TypeError("Failed to fetch")]) {
      serve(page({ [ESTIMATE]: answer }));
      const { unmount } = render(<FoodView />);
      await open(/^Koffie met melk/);
      await userEvent.click(await screen.findByRole("button", { name: LINK }));
      expect(await screen.findByRole("alert")).toHaveTextContent("De coach kon dit nu niet schatten. Probeer het opnieuw.");
      expect(screen.getByRole("button", { name: LINK })).toBeEnabled();
      unmount();
    }
  });

  it("a retry that succeeds takes the earlier error words away", async () => {
    let n = 0;
    serve(page({ [ESTIMATE]: () => (n++ === 0 ? problem(502, "ESTIMATE_FAILED") : json(FILL)) }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await screen.findByRole("alert");
    await userEvent.click(screen.getByRole("button", { name: LINK }));
    await waitFor(() => expect(protein()).toHaveValue("2,4"));
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("COACH_UNAVAILABLE shows its own row and removes the link (F32.5 c)", async () => {
    serve(page({ [ESTIMATE]: problem(503, "COACH_UNAVAILABLE") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    expect(await screen.findByText(/^Schatten doet de coach, en je hebt nog geen taalmodel gekoppeld\./)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: LINK })).toBeNull();
  });

  it("ENTRY_NOT_FOUND closes the editor, says it in the slot and reads the day again (F32.5 d)", async () => {
    const fetch = serve(page({ [ESTIMATE]: problem(404, "ENTRY_NOT_FOUND") }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    expect(await screen.findByText("Dit staat niet meer in je dag. We laden hem opnieuw.")).toBeInTheDocument();
    expect(screen.queryByRole("form")).toBeNull();
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/food")).toHaveLength(2));
  });

  it("the request carries the app language", async () => {
    setActiveLang("en");
    const fetch = serve(page({ [ESTIMATE]: json(FILL) }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: "Let the coach estimate" }));
    await waitFor(() => expect(fetch.calls()).toContain(`POST /api/food/entries/90/estimate-macros`));
    expect(JSON.parse(String((fetch.mock.calls.find((c) => String(c[0]).endsWith("estimate-macros"))?.[1] as RequestInit).body))).toEqual({ language: "en" });
  });

  it("a 404 without a code (an older server) removes the link silently", async () => {
    serve(page({ [ESTIMATE]: new Response(null, { status: 404 }) }));
    render(<FoodView />);
    await open(/^Koffie met melk/);
    await userEvent.click(await screen.findByRole("button", { name: LINK }));
    await waitFor(() => expect(screen.queryByRole("button", { name: LINK })).toBeNull());
    expect(screen.queryByRole("alert")).toBeNull();
  });
});
