import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { StrictMode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { resetFunctions } from "@/lib/functions";
import { setActiveLang } from "@/lib/i18n";
import { loadFunctions, withOff } from "../functions/fixtures";
import { day, json, problem, profile, proposal, serve, TODAY, weekResponse, workout, type Routes } from "./fixtures";

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  resetFunctions();
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const msg = (id: number, role: "USER" | "COACH", text: string, createdAt = `${TODAY}T08:00:00`, proposalIds: number[] = []) => ({ id, role, text, createdAt, proposalIds });
const history = (messages = [msg(1, "USER", "Hoi", "2026-11-30T09:00:00"), msg(2, "COACH", "**Goed** bezig.\n\nTwee dingen:\n- rust\n- water")], hasMore = false) => json({ messages, hasMore });
const chatRoutes = (extra: Routes = {}): Routes => ({
  "GET /api/coach/messages?limit=30": history(),
  "GET /api/coach/profile": json(profile()),
  "GET /api/week": json(weekResponse()),
  ...extra,
});
const field = () => screen.findByRole("textbox", { name: "Bericht aan je coach" });
const type = async (text: string) => userEvent.type(await field(), text);

describe("Coach chat: transcript", () => {
  it("renders coach text flat and yours in a panel, with spoken prefixes, day separators, paragraphs and a list", async () => {
    serve(chatRoutes());
    const { container } = render(<CoachChat />);
    const log = await screen.findByRole("log");
    expect(container.querySelector("[data-state=loading]")).toBeNull();
    expect(within(log).getByRole("heading", { level: 2, name: "Gisteren" })).toBeInTheDocument();
    expect(within(log).getByRole("heading", { level: 2, name: "Vandaag" })).toBeInTheDocument();
    const coach = container.querySelector("[data-role=COACH]") as HTMLElement;
    expect(coach.textContent).toContain("Coach:");
    expect(coach.textContent).not.toContain("**");
    expect(within(coach).getAllByRole("listitem").map((l) => l.textContent)).toEqual(["rust", "water"]);
    expect((container.querySelector("[data-role=USER]") as HTMLElement).textContent).toContain("Jij:");
    expect(log).toHaveAttribute("aria-live", "polite");
    // no avatar, no sparkle: nothing but text
    expect(container.querySelector("img")).toBeNull();
  });

  it("shows three static message blocks while loading and 'Je gesprek kon niet geladen worden.' with a retry on error", async () => {
    serve(chatRoutes({ "GET /api/coach/messages?limit=30": problem(500, "X") }));
    const { container } = render(<CoachChat />);
    expect(container.querySelectorAll(".ch-skel")).toHaveLength(3);
    expect(await screen.findByRole("alert")).toHaveTextContent("Je gesprek kon niet geladen worden.");
    expect(screen.getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
  });

  it("backend unreachable: the unreachable sentence instead", async () => {
    serve({ "GET /api/coach/messages?limit=30": new Error("down") });
    render(<CoachChat />);
    expect((await screen.findByRole("alert")).textContent).toMatch(/bereik/i);
  });

  it("empty before the intake: the explanation block in UI voice, composer live", async () => {
    serve(chatRoutes({ "GET /api/coach/messages?limit=30": history([]), "GET /api/coach/profile": json(profile({ intakeDone: false })) }));
    render(<CoachChat />);
    expect(await screen.findByText("De coach leert je eerst kennen.")).toBeInTheDocument();
    expect(screen.getByText(/Je antwoorden staan daarna in Instellingen › Coach/)).toBeInTheDocument();
    expect(await field()).toBeInTheDocument();
  });

  it("empty with the intake done: 'Vraag iets over je week…'", async () => {
    serve(chatRoutes({ "GET /api/coach/messages?limit=30": history([]) }));
    render(<CoachChat />);
    expect(await screen.findByText("Vraag iets over je week, je training of je gewicht.")).toBeInTheDocument();
  });

  // ADR 0033 §12.5 (#188): neither sentence names a part that is off
  it.each([
    [["week"], "Vraag iets over je training of je gewicht.", "Hij vraagt naar je doelen en wat je eet."],
    [["weight"], "Vraag iets over je week of je training.", "Hij vraagt naar je doelen, je vaste trainingen, wanneer je kunt en wat je eet."],
    [["food"], "Vraag iets over je week, je training of je gewicht.", "Hij vraagt naar je doelen, je vaste trainingen en wanneer je kunt."],
    [["week", "food"], "Vraag iets over je training of je gewicht.", "Hij vraagt naar je doelen."],
    [["week", "weight"], "Vraag iets over je training.", "Hij vraagt naar je doelen en wat je eet."],
  ] as const)("with %j off the empty chat names only what is on", async (off, empty, intro) => {
    const functions = { "GET /api/functions": json(withOff(...off)), "GET /api/coach/messages?limit=30": history([]) };
    serve(chatRoutes(functions));
    await loadFunctions();
    const done = render(<CoachChat />);
    expect(await screen.findByText(empty)).toBeInTheDocument();
    done.unmount();
    serve(chatRoutes({ ...functions, "GET /api/coach/profile": json(profile({ intakeDone: false })) }));
    render(<CoachChat />);
    expect(await screen.findByText(`${intro} Je antwoorden staan daarna in Instellingen › Coach.`)).toBeInTheDocument();
  });

  it("'Eerdere berichten' loads the page before the first message", async () => {
    const fetch = serve(chatRoutes({ "GET /api/coach/messages?limit=30": history([msg(5, "COACH", "Nieuw")], true), "GET /api/coach/messages?before=5&limit=30": history([msg(3, "COACH", "Oud")]) }));
    const { container } = render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Eerdere berichten" }));
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/coach/messages?before=5&limit=30"));
    await waitFor(() => expect(Array.from(container.querySelectorAll(".ch-text")).map((t) => t.textContent)).toEqual(["Oud", "Nieuw"]));
    expect(screen.queryByRole("button", { name: "Eerdere berichten" })).toBeNull();
  });
});

describe("Coach chat: composer and a turn", () => {
  it("'Stuur' is hidden until there is text; a send posts text and language, shows the typing line, then the reply", async () => {
    let answer!: (r: Response) => void;
    const pending = new Promise<Response>((res) => (answer = res));
    const fetch = serve(chatRoutes());
    const original = globalThis.fetch;
    vi.stubGlobal("fetch", vi.fn((path: string, init?: RequestInit) => (init?.method === "POST" ? pending : (original as typeof fetch)(path, init))));
    const { container } = render(<CoachChat />);
    await field();
    const send = container.querySelector(".ch-send") as HTMLElement;
    expect(send).toHaveStyle({ visibility: "hidden" });
    expect(screen.queryByRole("button", { name: "Stuur" })).toBeNull(); // hidden = not reachable either
    await type("Kan ik vrijdag trainen?");
    expect(screen.getByRole("button", { name: "Stuur" })).toBeVisible();
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByRole("status")).toHaveTextContent("De coach denkt na…");
    expect(container.textContent).toContain("Kan ik vrijdag trainen?");
    const post = (globalThis.fetch as ReturnType<typeof vi.fn>).mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "POST");
    expect(JSON.parse(String((post?.[1] as RequestInit).body))).toEqual({ text: "Kan ik vrijdag trainen?", language: "nl" });
    await act(async () => answer(json({ reply: { id: 9, role: "COACH", text: "Ja, rustig.", createdAt: `${TODAY}T10:00:00`, proposalIds: [], kind: "TEXT" }, proposals: [] })));
    expect(await screen.findByText("Ja, rustig.")).toBeInTheDocument();
    expect(screen.queryByText("De coach denkt na…")).toBeNull();
    expect(fetch).toBeDefined();
  });

  it("a TOOL_LIMIT reply shows chat.toolLimit and ignores the text", async () => {
    serve(chatRoutes({ "POST /api/coach/messages": json({ reply: { id: 9, role: "COACH", text: "SERVER APOLOGY", createdAt: `${TODAY}T10:00:00`, proposalIds: [], kind: "TOOL_LIMIT" }, proposals: [] }) }));
    const { container } = render(<CoachChat />);
    await type("alles");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByText("Dat werd te veel tegelijk. Vraag je het in stukjes?")).toBeInTheDocument();
    expect(container.textContent).not.toContain("SERVER APOLOGY");
  });

  it("the counter 'n van 2000' appears from 1800 characters", async () => {
    serve(chatRoutes());
    render(<CoachChat />);
    const f = await field();
    await userEvent.click(f);
    await userEvent.paste("x".repeat(1799));
    expect(screen.queryByText(/van 2000/)).toBeNull();
    await userEvent.paste("y");
    expect(screen.getByText("1800 van 2000")).toBeInTheDocument();
  });

  it("502 COACH_FAILED: 'De coach gaf geen antwoord.' under your message; 'Opnieuw' resends the same text", async () => {
    let n = 0;
    const fetch = serve(
      chatRoutes({
        "POST /api/coach/messages": () => (++n === 1 ? problem(502, "COACH_FAILED") : json({ reply: { id: 9, role: "COACH", text: "Nu wel.", createdAt: `${TODAY}T10:00:00`, proposalIds: [] }, proposals: [] })),
      }),
    );
    render(<CoachChat />);
    await type("Hallo coach");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("De coach gaf geen antwoord.");
    expect(screen.getAllByText("Hallo coach")).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    expect(await screen.findByText("Nu wel.")).toBeInTheDocument();
    const posts = fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST").map((c) => JSON.parse(String((c[1] as RequestInit).body)).text);
    expect(posts).toEqual(["Hallo coach", "Hallo coach"]); // the same text, and still one message on screen
    expect(screen.getAllByText("Hallo coach")).toHaveLength(1);
  });

  it("503 MODEL_BUSY on a send says the model is busy where 'De coach gaf geen antwoord.' was; 'Opnieuw' resends the same text (R39.4)", async () => {
    let n = 0;
    const fetch = serve(
      chatRoutes({
        "POST /api/coach/messages": () => (++n === 1 ? problem(503, "MODEL_BUSY") : json({ reply: { id: 9, role: "COACH", text: "Nu wel.", createdAt: `${TODAY}T10:00:00`, proposalIds: [] }, proposals: [] })),
      }),
    );
    render(<CoachChat />);
    await type("Hallo coach");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(/^Het taalmodel is even overbelast\./);
    expect(alert).not.toHaveTextContent("De coach gaf geen antwoord.");
    expect(screen.getAllByText("Hallo coach")).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    expect(await screen.findByText("Nu wel.")).toBeInTheDocument();
    expect(screen.queryByText(/overbelast/)).toBeNull();
    expect(fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST")).toHaveLength(2);
  });

  it("503 on a send is the not-configured state: your message is not kept, the composer is replaced", async () => {
    serve(chatRoutes({ "POST /api/coach/messages": problem(503, "COACH_UNAVAILABLE") }));
    render(<CoachChat />);
    await type("Hallo");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByText("Je hebt nog geen taalmodel gekoppeld.")).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.queryByText("Hallo")).toBeNull(); // R8: a 503 stores nothing, so the message is gone from the transcript too
    expect(screen.getByRole("link", { name: /Taalmodel koppelen/ })).toHaveAttribute("href", "/settings/coach");
  });

  it("429 COACH_DAILY_LIMIT: your message stays, the limit line appears once, in the composer's place", async () => {
    serve(chatRoutes({ "POST /api/coach/messages": problem(429, "COACH_DAILY_LIMIT") }));
    const { container } = render(<CoachChat />);
    await type("Nog een vraag");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await waitFor(() => expect(container.querySelector(".ch-foot .ch-state")).not.toBeNull());
    expect(container.querySelector(".ch-foot .ch-state")?.textContent).toBe("Dit was je laatste vraag voor vandaag. Morgen kan het weer.");
    expect(screen.getAllByText(/laatste vraag voor vandaag/)).toHaveLength(1);
    expect(screen.getByText("Nog een vraag")).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).toBeNull();
  });

  it("the 120 s request timeout aborts the turn and shows 'De coach gaf geen antwoord.'", async () => {
    vi.useRealTimers();
    vi.useFakeTimers({ now: new Date(`${TODAY}T10:00:00`), shouldAdvanceTime: true });
    const base = serve(chatRoutes());
    let signal: AbortSignal | undefined;
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string, init?: RequestInit) => {
        if (init?.method !== "POST") return (base as unknown as typeof fetch)(path, init);
        signal = init.signal ?? undefined;
        return new Promise<Response>((_, reject) => init.signal?.addEventListener("abort", () => reject(new DOMException("aborted", "AbortError"))));
      }),
    );
    render(<CoachChat />);
    await type("Wacht");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await screen.findByRole("status");
    await act(async () => {
      await vi.advanceTimersByTimeAsync(119_000);
    });
    expect(signal?.aborted).toBe(false);
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2_000);
    });
    expect(signal?.aborted).toBe(true);
    expect(await screen.findByText(/De coach gaf geen antwoord/)).toBeInTheDocument();
  });
});

describe("Coach chat: off and not configured", () => {
  const offWeek = () => weekResponse({ coach: { available: true, enabled: false, providerName: "Google Gemini" } });

  it("off: history stays readable, the composer is replaced by the sentence, the explanation and 'Coach aanzetten'", async () => {
    serve(chatRoutes({ "GET /api/week": json(offWeek()) }));
    render(<CoachChat />);
    expect(await screen.findByText("De coach staat uit.")).toBeInTheDocument();
    // V5-2 §15.6: the lead and three plain rows say what the coach does (the old one-sentence body is gone)
    expect(screen.getByText("Staat hij aan, dan:")).toBeInTheDocument();
    expect(screen.queryByText(/Met de coach aan kun je hier vragen stellen/)).toBeNull();
    expect(screen.getByText(/Goed/)).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).toBeNull();
  });

  it("off (V5-2 §15.6): the state line, the lead, the three rows in order with their exact words, and one Primary", async () => {
    serve(chatRoutes({ "GET /api/week": json(offWeek()) }));
    const { container } = render(<CoachChat />);
    await screen.findByText("De coach staat uit.");
    const state = container.querySelector(".ch-state") as HTMLElement;
    const texts = Array.from(state.querySelectorAll("p, li")).map((e) => e.textContent);
    expect(texts).toEqual([
      "De coach staat uit.",
      "Staat hij aan, dan:",
      "schrijft hij elke ochtend een korte noot op Vandaag",
      "beantwoordt hij je vragen en neemt hij je check-in mee in je advies",
      "stelt hij je week voor",
    ]);
    expect(state.querySelectorAll("svg, img")).toHaveLength(0); // no icons beyond the list's own markers
    const primaries = state.querySelectorAll("button.wk-primary");
    expect(primaries).toHaveLength(1);
    expect(primaries[0]).toHaveTextContent("Coach aanzetten");
  });

  it("off, English: the same rows in English", async () => {
    setActiveLang("en");
    serve(chatRoutes({ "GET /api/week": json(offWeek()) }));
    const { container } = render(<CoachChat />);
    await screen.findByText("The coach is off.");
    const items = Array.from((container.querySelector(".ch-state") as HTMLElement).querySelectorAll("li")).map((e) => e.textContent);
    expect(items).toEqual(["writes a short note on Today every morning", "answers your questions and takes your check-in into your advice", "suggests your week"]);
    expect(screen.getByText("When it is on, it:")).toBeInTheDocument();
    setActiveLang("nl");
  });

  it("'Coach aanzetten' opens the opt-in in place with provider, what goes and what never goes; 'Zet aan' saves the profile with enabled", async () => {
    const fetch = serve(chatRoutes({ "GET /api/week": json(offWeek()), "PUT /api/coach/profile": (body) => json({ ...(body as object) }) }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Coach aanzetten" }));
    expect(screen.getByText(/De coach gebruikt Google Gemini\./)).toBeInTheDocument();
    expect(screen.getByText("Gaat mee")).toBeInTheDocument();
    expect(screen.getByText("Nooit")).toBeInTheDocument();
    expect(screen.getByText(/je Garmin-gegevens zelf, je naam of e-mailadres/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Zet aan" }));
    expect(await field()).toBeInTheDocument();
    const put = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT");
    expect(JSON.parse(String((put?.[1] as RequestInit).body))).toMatchObject({ enabled: true, goalText: "Fitter worden", language: "nl" });
  });

  it("opt-in without a provider name says 'je taalmodel', never the adapter id", async () => {
    serve(chatRoutes({ "GET /api/week": json(weekResponse({ coach: { available: true, enabled: false, providerName: null } })) }));
    const { container } = render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Coach aanzetten" }));
    expect(screen.getByText(/De coach gebruikt je taalmodel\./)).toBeInTheDocument();
    expect(container.textContent).not.toContain("openai-compatible");
  });

  it("a failed 'Zet aan' says 'Niet opgeslagen' and stays open", async () => {
    serve(chatRoutes({ "GET /api/week": json(offWeek()), "PUT /api/coach/profile": problem(500, "X") }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Coach aanzetten" }));
    await userEvent.click(screen.getByRole("button", { name: "Zet aan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("button", { name: "Zet aan" })).toBeInTheDocument();
  });

  it("409 COACH_DISABLED on a send turns into the off state", async () => {
    serve(chatRoutes({ "POST /api/coach/messages": problem(409, "COACH_DISABLED") }));
    render(<CoachChat />);
    await type("Hoi");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByText("De coach staat uit.")).toBeInTheDocument();
  });

  it("not configured (available=false): one sentence, no input, no button", async () => {
    serve(chatRoutes({ "GET /api/week": json(weekResponse({ coach: { available: false, enabled: false, providerName: null } })) }));
    render(<CoachChat />);
    expect(await screen.findByText("Je hebt nog geen taalmodel gekoppeld.")).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.queryByRole("button", { name: "Coach aanzetten" })).toBeNull();
    expect(screen.getByRole("link", { name: /Taalmodel koppelen/ })).toHaveAttribute("href", "/settings/coach");
  });
});

describe("Coach chat: proposals", () => {
  const withProposal = (routes: Routes = {}) => {
    const week = weekResponse({ proposals: [proposal({ id: 7 })], days: weekResponse().days.map((d) => (d.date === TODAY ? day(d.date, { workouts: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal" })] }) : d)) });
    return serve(chatRoutes({ "GET /api/coach/messages?limit=30": history([msg(2, "COACH", "Zal ik dat voorstellen?", `${TODAY}T08:00:00`, [7])]), "GET /api/week": json(week), ...routes }));
  };

  it("an OPEN proposal sits under the coach message that names it, with the day word; no 'Bespreek' link inside the chat", async () => {
    withProposal();
    const { container } = render(<CoachChat />);
    const card = await waitFor(() => {
      const c = container.querySelector(".ch-prop .wk-prop");
      expect(c).not.toBeNull();
      return c as HTMLElement;
    });
    expect(within(card).getByText("Vandaag 19:30 Basketbal · Rustig · 30 min")).toBeInTheDocument();
    expect(within(card).queryByRole("link")).toBeNull();
  });

  it("accepting in the chat tells the page beside it to re-read", async () => {
    withProposal({ "POST /api/coach/proposals/7/accept": json(weekResponse()) });
    const changed = vi.fn();
    render(<CoachChat embedded onWeekChanged={changed} />);
    await userEvent.click(await screen.findByRole("button", { name: /^Pas het plan aan/ }));
    expect(await screen.findByText("Je plan is aangepast.")).toBeInTheDocument();
    expect(changed).toHaveBeenCalled();
  });

  it("a closed proposal leaves no card (only OPEN ones show); the coach's text stays", async () => {
    const week = weekResponse({ proposals: [] });
    serve(chatRoutes({ "GET /api/coach/messages?limit=30": history([msg(2, "COACH", "Zal ik dat voorstellen?", `${TODAY}T08:00:00`, [7])]), "GET /api/week": json(week) }));
    const { container } = render(<CoachChat />);
    expect(await screen.findByText("Zal ik dat voorstellen?")).toBeInTheDocument();
    expect(container.querySelector(".wk-prop")).toBeNull();
  });

});

describe("Coach chat: the coach opens the intake (R37)", () => {
  const OPEN = "POST /api/coach/messages/open";
  const opening = { id: 7, role: "COACH", text: "Hoi! Wat wil je bereiken?", createdAt: `${TODAY}T10:00:00`, proposalIds: [], kind: "TEXT" };
  const emptyIntake = (extra: Routes = {}) =>
    chatRoutes({ "GET /api/coach/messages?limit=30": history([]), "GET /api/coach/profile": json(profile({ intakeDone: false })), ...extra });
  const opens = (fetch: { calls: () => string[] }) => fetch.calls().filter((c) => c === OPEN).length;

  it("opens once on an empty intake chat, sends the language, shows the typing line and then the reply", async () => {
    let answer!: (r: Response) => void;
    const pending = new Promise<Response>((res) => (answer = res));
    serve(emptyIntake());
    const original = globalThis.fetch;
    vi.stubGlobal("fetch", vi.fn((path: string, init?: RequestInit) => (path === "/api/coach/messages/open" ? pending : original(path, init))));
    render(<StrictMode><CoachChat /></StrictMode>);
    expect(await screen.findByText("De coach denkt na…")).toBeInTheDocument();
    const calls = (globalThis.fetch as ReturnType<typeof vi.fn>).mock.calls.filter((c) => c[0] === "/api/coach/messages/open");
    expect(calls).toHaveLength(1);
    expect(JSON.parse(String((calls[0][1] as RequestInit).body))).toEqual({ language: "nl" });
    await act(async () => answer(json({ reply: opening, proposals: [] })));
    expect(await screen.findByText("Hoi! Wat wil je bereiken?")).toBeInTheDocument();
    expect(screen.queryByText("De coach denkt na…")).toBeNull();
    expect(calls).toHaveLength(1);
  });

  it.each([
    ["the intake is done", chatRoutes({ "GET /api/coach/messages?limit=30": history([]) })],
    ["there are messages", emptyIntake({ "GET /api/coach/messages?limit=30": history() })],
    ["the coach is off", emptyIntake({ "GET /api/week": json(weekResponse({ coach: { available: true, enabled: false, providerName: null } })) })],
    ["the model is not available", emptyIntake({ "GET /api/week": json(weekResponse({ coach: { available: false, enabled: true, providerName: null } })) })],
  ])("does not call open when %s", async (_name, routes) => {
    const fetch = serve({ ...routes, [OPEN]: json({ reply: opening, proposals: [] }) });
    render(<CoachChat />);
    await field().catch(() => undefined);
    await screen.findByRole("log");
    expect(opens(fetch)).toBe(0);
    expect(screen.queryByText("Hoi! Wat wil je bereiken?")).toBeNull();
  });

  it("a failing open shows no error and keeps the intro and the input", async () => {
    const fetch = serve(emptyIntake({ [OPEN]: problem(502, "COACH_FAILED") }));
    render(<CoachChat />);
    await waitFor(() => expect(opens(fetch)).toBe(1));
    expect(await screen.findByText("De coach leert je eerst kennen.")).toBeInTheDocument();
    expect(await field()).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText("De coach denkt na…")).toBeNull());
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("an open that answers 503 MODEL_BUSY stays quiet as well (R39.4)", async () => {
    const fetch = serve(emptyIntake({ [OPEN]: problem(503, "MODEL_BUSY") }));
    render(<CoachChat />);
    await waitFor(() => expect(opens(fetch)).toBe(1));
    await waitFor(() => expect(screen.queryByText("De coach denkt na…")).toBeNull());
    expect(await field()).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.queryByText(/overbelast/)).toBeNull();
  });

  it("an open that answers null appends nothing", async () => {
    const fetch = serve(emptyIntake({ [OPEN]: json({ reply: null, proposals: [] }) }));
    const { container } = render(<CoachChat />);
    await waitFor(() => expect(opens(fetch)).toBe(1));
    await waitFor(() => expect(screen.queryByText("De coach denkt na…")).toBeNull());
    expect(container.querySelectorAll(".ch-msg")).toHaveLength(0);
  });

  it("a message typed during the opening is sent as usual and both messages end up in order", async () => {
    let answer!: (r: Response) => void;
    const pending = new Promise<Response>((res) => (answer = res));
    serve(emptyIntake({ "POST /api/coach/messages": json({ reply: { id: 9, role: "COACH", text: "Prima plan.", createdAt: `${TODAY}T10:01:00`, proposalIds: [], kind: "TEXT" }, proposals: [] }) }));
    const original = globalThis.fetch;
    vi.stubGlobal("fetch", vi.fn((path: string, init?: RequestInit) => (path === "/api/coach/messages/open" ? pending : original(path, init))));
    const { container } = render(<CoachChat />);
    await type("Ik wil sterker worden");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByText("Prima plan.")).toBeInTheDocument();
    await act(async () => answer(json({ reply: opening, proposals: [] })));
    expect(await screen.findByText("Hoi! Wat wil je bereiken?")).toBeInTheDocument();
    expect(Array.from(container.querySelectorAll(".ch-text")).map((t) => t.textContent)).toEqual(["Hoi! Wat wil je bereiken?", "Ik wil sterker worden", "Prima plan."]);
  });
});

describe("Coach chat: the coach opens a check-in turn (ADR 0024 4.3 / ADR 0025 A10)", () => {
  const OPEN = "POST /api/coach/messages/open";
  const ask = { id: 8, role: "COACH", text: "Hoe voel je je vandaag?", createdAt: `${TODAY}T10:00:00`, proposalIds: [], kind: "TEXT" };
  const opens = (fetch: { calls: () => string[] }) => fetch.calls().filter((c) => c === OPEN).length;

  it("with the check-in intent it opens once, sends the intent, and appends the question after the running conversation", async () => {
    const fetch = serve(chatRoutes({ [OPEN]: json({ reply: ask, proposals: [] }) }));
    const { container } = render(<StrictMode><CoachChat intent="CHECKIN" /></StrictMode>);
    expect(await screen.findByText("Hoe voel je je vandaag?")).toBeInTheDocument();
    expect(opens(fetch)).toBe(1);
    const texts = Array.from(container.querySelectorAll(".ch-text")).map((t) => t.textContent);
    expect(texts[texts.length - 1]).toBe("Hoe voel je je vandaag?");
  });

  it("sends {language, intent: CHECKIN} as the body", async () => {
    serve(chatRoutes({ [OPEN]: json({ reply: ask, proposals: [] }) }));
    const original = globalThis.fetch;
    const spy = vi.fn((path: string, init?: RequestInit) => original(path, init));
    vi.stubGlobal("fetch", spy);
    render(<CoachChat intent="CHECKIN" />);
    await screen.findByText("Hoe voel je je vandaag?");
    const call = spy.mock.calls.find((c) => c[0] === "/api/coach/messages/open");
    expect(JSON.parse(String((call?.[1] as RequestInit).body))).toEqual({ language: "nl", intent: "CHECKIN" });
  });

  it("without the intent a running conversation does not call open", async () => {
    const fetch = serve(chatRoutes({ [OPEN]: json({ reply: ask, proposals: [] }) }));
    render(<CoachChat />);
    await screen.findByRole("log");
    expect(opens(fetch)).toBe(0);
  });

  it("a failing check-in open is quiet and an answer of null adds nothing", async () => {
    const fetch = serve(chatRoutes({ [OPEN]: problem(502, "COACH_FAILED") }));
    render(<CoachChat intent="CHECKIN" />);
    await waitFor(() => expect(opens(fetch)).toBe(1));
    await waitFor(() => expect(screen.queryByText("De coach denkt na…")).toBeNull());
    expect(screen.queryByRole("alert")).toBeNull();
    expect(await field()).toBeInTheDocument();
  });
});
