import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { SpotHelp } from "@/components/coach/SpotHelp";
import { setActiveLang } from "@/lib/i18n";
import { stubFetch, writes } from "../strength/helpers";
import { fixtures, json, partOf, withDone } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/body/lower-back", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

const serve = (part: string, body: unknown = partOf(part)) => stubFetch((method, path) => (method === "GET" && path === `/api/body/suggestions/${part}` ? json(body) : undefined));
/** The answer is drawn. Not the heading alone: the loading state has the same heading, so a slow run asserted too early. */
const ready = async () => {
  await waitFor(() => expect(document.querySelector("[data-state=ready]")).not.toBeNull());
  expect(screen.getByRole("heading", { level: 2, name: "Wat helpt" })).toBeInTheDocument();
};
const names = () => screen.getAllByRole("link").map((a) => a.querySelector("b")?.textContent ?? a.textContent);

describe("Wat helpt (spot page, ADR 0016 fixtures)", () => {
  it("STRETCH: mode line, rows with photo / name / role / link to the exercise for this part, gedaan mark, held line to Kracht", async () => {
    setActiveLang("nl");
    serve("lower-back");
    const { container } = render(<SpotHelp part="lower-back" />);
    await ready();
    expect(screen.getByText("Rek en beweeg dit gebied")).toBeInTheDocument();
    expect(screen.queryByText("Laat het nakijken als het blijft")).toBeNull();
    const rows = within(screen.getByRole("list", { name: "Oefeningen voor dit gebied" })).getAllByRole("listitem");
    expect(rows).toHaveLength(3);
    const first = within(rows[0]).getByRole("link");
    expect(first).toHaveAttribute("href", "/exercises/Hug_Knees_To_Chest?part=lower-back");
    expect(first).toHaveTextContent("Hug Knees To ChestRekken");
    const img = first.querySelector("img");
    expect(img).toHaveAttribute("src", "/api/exercises/Hug_Knees_To_Chest/photos/0");
    expect(img).toHaveAttribute("loading", "lazy");
    expect(img).toHaveAttribute("width");
    expect(img).toHaveAttribute("height");
    expect(within(rows[2]).getByRole("link")).toHaveTextContent("Standing Pelvic TiltLosmaken");
    // doneToday: the toggle is pressed; the others are the same outline toggle, not pressed. Gedaan sits on line 2, outside the link (D7).
    expect(within(rows[0]).getByRole("button", { name: "Gedaan: Hug Knees To Chest" })).toHaveAttribute("aria-pressed", "true");
    expect(within(rows[1]).getByRole("button", { name: "Gedaan: Pyramid" })).toHaveAttribute("aria-pressed", "false");
    expect(within(rows[1]).getByRole("link").querySelector("button")).toBeNull();
    expect(screen.queryByRole("heading", { name: "Sterker maken" })).toBeNull();
    // The held weight belongs to the knee now (ADR 0016 P9), not to this spot.
    expect(screen.queryByText(/niet zwaarder/)).toBeNull();
    expect(container.querySelector("[data-state=ready]")).toHaveAttribute("data-mode", "STRETCH");
  });

  it("the held weights for this part are one row to Kracht (also in GENTLE mode)", async () => {
    setActiveLang("nl");
    serve("knee-left");
    render(<SpotHelp part="knee-left" />);
    await ready();
    const door = screen.getByRole("link", { name: /Kracht: voor nu niet zwaarder/ });
    expect(door).toHaveAttribute("href", "/workouts/strength");
    expect(door).toHaveTextContent("Romanian deadlift 30 kg");
  });

  it("several held weights still make one row, joined with ·", async () => {
    setActiveLang("nl");
    const p = partOf("knee-left");
    const second = { ...p.held[0], adviceId: "HOLD:SQUAT.GOBLET_SQUAT:1", exerciseKey: "SQUAT.GOBLET_SQUAT", stayKg: 16 };
    serve("knee-left", { ...p, held: [...p.held, second] });
    render(<SpotHelp part="knee-left" />);
    await ready();
    expect(screen.getAllByRole("link", { name: /niet zwaarder/ })).toHaveLength(1);
    expect(screen.getByText(/Romanian deadlift 30 kg · Goblet squat 16 kg/)).toBeInTheDocument();
  });

  it("STRETCH without a hold shows no held line", async () => {
    setActiveLang("nl");
    serve("hamstring-inner-right");
    render(<SpotHelp part="hamstring-inner-right" />);
    await ready();
    expect(names()).toEqual(["Hamstring Stretch"]);
    expect(screen.queryByText(/niet zwaarder/)).toBeNull();
  });

  it("recurring STRETCH: the Sterker maken sub-list (STRENGTH, role word Kracht) follows the rows, before the held line", async () => {
    setActiveLang("nl");
    const p = partOf("middle-trapezius-left");
    serve("middle-trapezius-left", { ...p, held: fixtures.all.held });
    render(<SpotHelp part="middle-trapezius-left" />);
    await ready();
    expect(names()).toEqual(["Upper Back Stretch", "Spinal Stretch", "Middle Back Stretch", "Dumbbell Incline Row", "Seated Cable Rows", "Kracht: voor nu niet zwaarder"]);
    const stronger = screen.getByRole("heading", { level: 3, name: "Sterker maken" });
    const list = screen.getByRole("list", { name: "Oefeningen om dit gebied sterker te maken" });
    expect(stronger.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(list).getAllByRole("listitem")[0]).toHaveTextContent("Dumbbell Incline RowKracht");
    expect(within(list).getAllByRole("link")[0]).toHaveAttribute("href", "/exercises/Dumbbell_Incline_Row?part=middle-trapezius-left");
    const held = screen.getByRole("link", { name: /niet zwaarder/ });
    expect(list.compareDocumentPosition(held) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("GENTLE with physio: gentle mode line, then the physio line, then the rows", async () => {
    setActiveLang("nl");
    serve("knee-left");
    render(<SpotHelp part="knee-left" />);
    await ready();
    const mode = screen.getByText("Rustig bewegen, niets forceren");
    const physio = screen.getByText("Laat het nakijken als het blijft");
    const list = screen.getByRole("list", { name: "Oefeningen voor dit gebied" });
    expect(mode.compareDocumentPosition(physio) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(physio.compareDocumentPosition(list) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(list).getAllByRole("listitem")).toHaveLength(2);
  });

  it("REST: only the mode line and the physio line, no rows, no Gedaan", async () => {
    setActiveLang("nl");
    serve("gastrocnemius-right");
    render(<SpotHelp part="gastrocnemius-right" />);
    await ready();
    expect(screen.getByText("Laat dit rusten")).toBeInTheDocument();
    expect(screen.getByText("Laat het nakijken als het blijft")).toBeInTheDocument();
    expect(screen.queryAllByRole("listitem")).toHaveLength(0);
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.queryByRole("link")).toBeNull();
  });

  it("never uses diagnosis or alarm words", async () => {
    setActiveLang("nl");
    serve("gastrocnemius-right");
    const { container } = render(<SpotHelp part="gastrocnemius-right" />);
    await ready();
    expect(container.textContent).not.toMatch(/blessure|letsel|diagnose|behandeling|geblesseerd|gevaar|waarschuwing/i);
  });

  it("a part with nothing open shows nothing (no section, no error)", async () => {
    setActiveLang("nl");
    const fn = serve("biceps-left", fixtures.closed);
    const { container } = render(<SpotHelp part="biceps-left" />);
    await waitFor(() => expect(fn).toHaveBeenCalled());
    await waitFor(() => expect(container.querySelector("[data-state=loading]")).toBeNull());
    expect(container).toBeEmptyDOMElement();
  });

  it("English copy follows the language", async () => {
    serve("knee-left");
    render(<SpotHelp part="knee-left" />);
    expect(await screen.findByText("Move gently, don't force it")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 2, name: "What helps" })).toBeInTheDocument();
    expect(screen.getByText("Have it checked if it stays")).toBeInTheDocument();
    expect(screen.getAllByText("Stretch").length).toBeGreaterThan(0);
  });

  it("loading shows the heading with a status for assistive tech", () => {
    setActiveLang("nl");
    serve("lower-back");
    const { container } = render(<SpotHelp part="lower-back" />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(screen.getByRole("status")).toHaveTextContent("Wat helpt laden…");
  });

  it("an error says so with a retry that reads again; unreachable says so in plain words", async () => {
    setActiveLang("nl");
    let n = 0;
    const fn = stubFetch((_m, path) => (path === "/api/body/suggestions/lower-back" ? (n++ === 0 ? new Error("down") : json(partOf("lower-back"))) : undefined));
    render(<SpotHelp part="lower-back" />);
    expect(await screen.findByRole("alert")).not.toHaveTextContent(/down|TypeError/);
    fireEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    await ready();
    expect(fn.mock.calls.filter(([p]) => p === "/api/body/suggestions/lower-back")).toHaveLength(2);
  });
});

describe("Gedaan on a row (tap = saved, D2/D3)", () => {
  it("the mark shows at once, the PUT carries the part, and the answer is kept", async () => {
    setActiveLang("nl");
    let release: (r: Response) => void = () => undefined;
    const fn = serve("lower-back");
    fn.mockImplementation((path: string, init?: RequestInit) =>
      init?.method === "PUT" ? new Promise<Response>((r) => (release = r)) : Promise.resolve(json(partOf("lower-back"))),
    );
    render(<SpotHelp part="lower-back" />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Gedaan: Pyramid" }));
    // Optimistic: the toggle is pressed while the PUT is still pending.
    const toggle = screen.getByRole("button", { name: "Gedaan: Pyramid" });
    expect(toggle).toHaveAttribute("aria-pressed", "true");
    expect(writes(fn)).toEqual([["PUT", "/api/exercises/Pyramid/done", { part: "lower-back" }]]);
    release(json(withDone(partOf("lower-back"), "Pyramid")));
    await waitFor(() => expect(screen.getByRole("button", { name: "Gedaan: Pyramid" })).toHaveAttribute("aria-pressed", "true"));
    expect(screen.queryByText(/Niet opgeslagen ·/)).toBeNull();
    // No timed undo, no extra control (D3): the same toggle is the only way back.
    expect(screen.queryByRole("button", { name: /ongedaan|undo|terug/i })).toBeNull();
  });

  it("tapping a done toggle takes it back: DELETE with the part, the toggle is unpressed at once", async () => {
    setActiveLang("nl");
    const fn = stubFetch((method, path) => {
      if (method === "DELETE") return json(partOf("lower-back"));
      return path === "/api/body/suggestions/lower-back" ? json(partOf("lower-back")) : undefined;
    });
    render(<SpotHelp part="lower-back" />);
    await ready();
    const toggle = screen.getByRole("button", { name: "Gedaan: Hug Knees To Chest" });
    expect(toggle).toHaveAttribute("aria-pressed", "true");
    fireEvent.click(toggle);
    expect(screen.getByRole("button", { name: "Gedaan: Hug Knees To Chest" })).toHaveAttribute("aria-pressed", "false");
    await waitFor(() => expect(fn.mock.calls.some(([, init]) => (init as RequestInit | undefined)?.method === "DELETE")).toBe(true));
    const del = fn.mock.calls.find(([, init]) => (init as RequestInit | undefined)?.method === "DELETE");
    expect(del?.[0]).toBe("/api/exercises/Hug_Knees_To_Chest/done?part=lower-back");
  });

  it("a failed write reverts the mark and says 'Niet opgeslagen · Opnieuw'; Opnieuw saves it", async () => {
    setActiveLang("nl");
    let puts = 0;
    const fn = stubFetch((method, path) => {
      if (method === "PUT") return puts++ === 0 ? json({ code: "BOOM" }, 500) : json(withDone(partOf("lower-back"), "Pyramid"));
      return path === "/api/body/suggestions/lower-back" ? json(partOf("lower-back")) : undefined;
    });
    render(<SpotHelp part="lower-back" />);
    await ready();
    fireEvent.click(screen.getByRole("button", { name: "Gedaan: Pyramid" }));
    expect(await screen.findByText(/Niet opgeslagen ·/)).toBeInTheDocument();
    const row = screen.getByRole("link", { name: /Pyramid/ }).closest("li") as HTMLElement;
    expect(within(row).getByRole("button", { name: "Gedaan: Pyramid" })).toHaveAttribute("aria-pressed", "false");
    fireEvent.click(within(row).getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(screen.queryByText(/Niet opgeslagen ·/)).toBeNull());
    expect(within(row).getByRole("button", { name: "Gedaan: Pyramid" })).toHaveAttribute("aria-pressed", "true");
    expect(writes(fn)).toEqual([
      ["PUT", "/api/exercises/Pyramid/done", { part: "lower-back" }],
      ["PUT", "/api/exercises/Pyramid/done", { part: "lower-back" }],
    ]);
  });
});
