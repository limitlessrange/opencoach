import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { ExerciseDetail } from "@/components/coach/ExerciseDetail";
import { setActiveLang } from "@/lib/i18n";
import { stubFetch, writes } from "../strength/helpers";
import { fixtures, json, partOf, problem, withDone } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/exercises/x", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

const ID = "Seated_Floor_Hamstring_Stretch";
const PART = "hamstring-inner-right";
const ex = (over: object = {}) => json({ ...fixtures.exercise, ...over });

function serve(over: { exercise?: Response; part?: Response; put?: () => Response } = {}) {
  return stubFetch((method, path) => {
    if (method === "PUT") return over.put?.() ?? json(withDone(partOf(PART), ID));
    if (path === `/api/exercises/${ID}`) return over.exercise ?? ex();
    if (path === `/api/body/suggestions/${PART}`) return over.part ?? json(partOf(PART));
    return undefined;
  });
}
const ready = () => screen.findByRole("heading", { level: 1, name: "Seated Floor Hamstring Stretch" });

describe("Exercise page (ADR 0016 exercise.json)", () => {
  it("NL: both photos, the Dutch steps, muscles in plain words, no equipment line for null, role under the title, back to the spot", async () => {
    setActiveLang("nl");
    serve();
    const { container } = render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    const photos = screen.getAllByRole("img");
    expect(photos.map((p) => p.getAttribute("src"))).toEqual([`/api/exercises/${ID}/photos/0`, `/api/exercises/${ID}/photos/1`]);
    expect(photos[0]).toHaveAttribute("alt", "Seated Floor Hamstring Stretch, foto 1 van 2");
    expect(photos[0]).toHaveAttribute("loading", "lazy");
    expect(photos[0]).toHaveAttribute("width");
    expect(photos[0]).toHaveAttribute("height");
    expect(screen.getByRole("heading", { level: 2, name: "Zo doe je het" })).toBeInTheDocument();
    const steps = within(screen.getByRole("list")).getAllByRole("listitem").map((li) => li.textContent);
    expect(steps).toEqual(fixtures.exercise.instructions.nl);
    expect(container.textContent).not.toContain("Sit on a mat");
    expect(screen.getByText("Hamstrings · ook kuiten")).toBeInTheDocument();
    // equipment: null is "not stated" upstream (Hamstring Stretch needs a strap): no line, never "Zonder materiaal".
    expect(screen.queryByText("Materiaal")).toBeNull();
    expect(container.textContent).not.toContain("Zonder materiaal");
    expect(screen.queryByText(/In Garmin/)).toBeNull(); // garmin: null
    expect(container.querySelector(".ui-head-sub, .ui-head")).toHaveTextContent("Rekken");
    expect(container.querySelector(`a[href="/body/${PART}"]`)).not.toBeNull();
  });

  it("EN: the English steps and muscle words", async () => {
    serve();
    render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    const steps = within(screen.getByRole("list")).getAllByRole("listitem").map((li) => li.textContent);
    expect(steps).toEqual(fixtures.exercise.instructions.en);
    expect(screen.getByRole("heading", { level: 2, name: "How to do it" })).toBeInTheDocument();
    expect(screen.getByText("Hamstrings · also calves")).toBeInTheDocument();
    expect(screen.queryByText("Equipment")).toBeNull();
  });

  it("shows 'In Garmin' with the humanised name when there is a Garmin match, equipment in words", async () => {
    setActiveLang("nl");
    serve({ exercise: ex({ garmin: "WARM_UP.STRETCH_HAMSTRING", equipment: "foam roll" }) });
    render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    expect(screen.getByText("In Garmin")).toBeInTheDocument();
    expect(screen.getByText("Stretch hamstring")).toBeInTheDocument();
    expect(screen.getByText("Materiaal")).toBeInTheDocument();
    expect(screen.getByText("Foamroller")).toBeInTheDocument();
  });

  it("equipment 'other' points at the steps instead of a meaningless 'Overig'", async () => {
    setActiveLang("nl");
    serve({ exercise: ex({ equipment: "other" }) });
    render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    expect(screen.getByText("Zie de stappen")).toBeInTheDocument();
  });

  it("without a part there is no Gedaan, and no read of any part", async () => {
    setActiveLang("nl");
    const fn = serve();
    render(<ExerciseDetail id={ID} part={null} />);
    await ready();
    expect(screen.queryByRole("button")).toBeNull();
    expect(fn.mock.calls.some(([p]) => String(p).startsWith("/api/body/"))).toBe(false);
  });

  it("an exercise already done today for this part shows the toggle pressed", async () => {
    setActiveLang("nl");
    // The fixture row list no longer holds this exercise (ADR 0016 P7): add it, done, to the part's spot.
    const p = partOf(PART);
    const row = { ...p.spot!.exercises[0], id: ID, name: "Seated Floor Hamstring Stretch", doneToday: true };
    serve({ part: json({ ...p, spot: { ...p.spot!, exercises: [row] } }) });
    render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    await waitFor(() => expect(screen.getByRole("button", { name: /^Gedaan:/ })).toHaveAttribute("aria-pressed", "true"));
  });

  it("Gedaan: the mark shows at once and the PUT carries the part", async () => {
    setActiveLang("nl");
    const fn = serve();
    render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    fireEvent.click(await screen.findByRole("button", { name: `Gedaan: Seated Floor Hamstring Stretch` }));
    expect(screen.getByRole("button", { name: /^Gedaan:/ })).toHaveAttribute("aria-pressed", "true");
    await waitFor(() => expect(writes(fn)).toEqual([["PUT", `/api/exercises/${ID}/done`, { part: PART }]]));
  });

  it("a failed Gedaan reverts and says 'Niet opgeslagen · Opnieuw'; Opnieuw saves it", async () => {
    setActiveLang("nl");
    let puts = 0;
    const fn = serve({ put: () => (puts++ === 0 ? json({ code: "BOOM" }, 500) : json(withDone(partOf(PART), ID))) });
    render(<ExerciseDetail id={ID} part={PART} />);
    await ready();
    fireEvent.click(await screen.findByRole("button", { name: /^Gedaan:/ }));
    expect(await screen.findByText(/Niet opgeslagen ·/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Gedaan:/ })).toHaveAttribute("aria-pressed", "false");
    fireEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    await waitFor(() => expect(screen.getByRole("button", { name: /^Gedaan:/ })).toHaveAttribute("aria-pressed", "true"));
    expect(writes(fn)).toHaveLength(2);
  });

  it("an unknown exercise (404 UNKNOWN_EXERCISE) is its own state, not a load error", async () => {
    setActiveLang("nl");
    serve({ exercise: problem(404, "UNKNOWN_EXERCISE") });
    const { container } = render(<ExerciseDetail id={ID} part={PART} />);
    expect(await screen.findByRole("heading", { level: 1, name: "Oefening niet gevonden" })).toBeInTheDocument();
    expect(container.querySelector("[data-state=not-found]")).not.toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("loading, error with retry, and unreachable with the way to Settings", async () => {
    setActiveLang("nl");
    let n = 0;
    stubFetch((_m, path) => (path === `/api/exercises/${ID}` ? (n++ === 0 ? json({ code: "BOOM" }, 500) : ex()) : undefined));
    const { container } = render(<ExerciseDetail id={ID} part={null} />);
    expect(container.querySelector("[data-state=loading]")).not.toBeNull();
    expect(await screen.findByRole("alert")).toHaveTextContent("Kon deze oefening niet laden");
    fireEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await ready();
  });

  it("unreachable backend says so and offers the server address", async () => {
    setActiveLang("nl");
    stubFetch(() => new Error("down"));
    render(<ExerciseDetail id={ID} part={null} />);
    expect(await screen.findByRole("alert")).not.toHaveTextContent("down");
    expect(screen.getByRole("link", { name: "Serveradres aanpassen" })).toHaveAttribute("href", "/settings");
  });
});
