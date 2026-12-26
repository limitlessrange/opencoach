import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodAddView } from "@/components/food/FoodAddView";
import { setActiveLang } from "@/lib/i18n";
import { day, emptyDay, entry, json, planned, problem, serve } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food/add",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  nav.push.mockClear();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => vi.useRealTimers());

describe("/food/add: the add flow as a page (web below 940)", () => {
  it("today: the title 'Toevoegen', a back link '‹ Eten' to /food, the panel with the planned meals first", async () => {
    serve({ "GET /api/food": json(day({ plannedMeals: [planned()] })) });
    render(<FoodAddView />);
    expect(await screen.findByRole("heading", { level: 1, name: "Toevoegen" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Eten$/ })).toHaveAttribute("href", "/food");
    expect(await screen.findByRole("radio", { name: "Gepland" })).toBeChecked();
  });

  it("another day: 'Toevoegen aan {date}', the back link keeps the date, and no slot is guessed", async () => {
    nav.params = new URLSearchParams("date=2026-11-30");
    serve({ "GET /api/food?date=2026-11-30": json(emptyDay({ date: "2026-11-30" })) });
    render(<FoodAddView />);
    expect(await screen.findByRole("heading", { level: 1, name: /^Toevoegen aan .*30/ })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Eten$/ })).toHaveAttribute("href", "/food?date=2026-11-30");
    // The title is there while the day still loads; the panel comes with the day.
    await userEvent.click(await screen.findByRole("radio", { name: "Snel" }));
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("");
  });

  it("?name= opens Snel with that name (a planned meal without calories)", async () => {
    nav.params = new URLSearchParams("name=Linzensoep");
    serve({ "GET /api/food": json(day()) });
    render(<FoodAddView />);
    expect(await screen.findByLabelText(/^Naam/)).toHaveValue("Linzensoep");
    expect(screen.getByRole("radio", { name: "Snel" })).toBeChecked();
  });

  it("the form's Annuleren goes back to the day; an add keeps the page open with its polite line", async () => {
    serve({ "GET /api/food": json(day()), "POST /api/food/entries": json(entry({ slot: "LUNCH", name: "Koek" }), 201) });
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("radio", { name: "Snel" }));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "100");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij lunch.");
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(nav.push).toHaveBeenCalledWith("/food");
  });

  it("an error answer on the day read: the words and a retry", async () => {
    serve({ "GET /api/food": problem(500, "X") });
    render(<FoodAddView />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Je eten kon niet geladen worden.");
    serve({ "GET /api/food": json(day()) });
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await waitFor(() => expect(screen.getByRole("radio", { name: "Zoeken" })).toBeInTheDocument());
  });
});
