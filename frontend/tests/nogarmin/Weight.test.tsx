// ADR 0033 section 5.3 (design D92 "Gewicht, canEnter"): manual weigh-ins on Gewicht.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeightView } from "@/components/weight/WeightView";
import { localToday } from "@/lib/dates";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, pageWidth, problem, serve, type Routes } from "../food/fixtures";
import { profile, weight } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";
import { weightManual } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  pageWidth(390);
});
afterEach(() => vi.restoreAllMocks());

const TODAY = () => localToday();
const routes = (extra: Routes = {}, w = weightManual()): Routes => ({
  "GET /api/weight": json(w),
  "GET /api/coach/profile": json(profile()),
  "GET /api/food": json(day()),
  "GET /api/food/target/history?weeks=8": json(history()),
  ...extra,
});
const open = async (r: Routes) => {
  const fetch = serve(r);
  const view = render(<WeightView />);
  await screen.findByRole("heading", { level: 1, name: "Gewicht" });
  await screen.findByRole("form", { name: "Gewicht invoeren" }).catch(() => undefined);
  await act(async () => {
    await new Promise((res) => setTimeout(res, 20));
  });
  return { ...view, fetch };
};
const kg = () => screen.getByLabelText("Gewicht in kg") as HTMLInputElement;

describe("Gewicht: entering a weigh-in", () => {
  it("canEnter: the form shows (kg empty, date today) and the 'comes from Garmin' line does not", async () => {
    await open(routes());
    expect(screen.getByRole("form", { name: "Gewicht invoeren" })).toBeInTheDocument();
    expect(kg().value).toBe("");
    expect((screen.getByLabelText("Datum") as HTMLInputElement).value).toBe(TODAY());
    expect(screen.queryByTestId("weight-source")).not.toBeInTheDocument();
  });

  it("without canEnter (a connected Garmin, no manual points) there is no form and the existing source line stays", async () => {
    await open(routes({}, weight()));
    expect(screen.queryByRole("form", { name: "Gewicht invoeren" })).not.toBeInTheDocument();
    expect(screen.getByTestId("weight-source")).toHaveTextContent("Je gewicht komt uit Garmin Connect");
  });

  it("after connecting a Garmin the form is gone, the manual points stay and one line says where the weight comes from now", async () => {
    await open(routes({}, { ...weightManual(), canEnter: false }));
    expect(screen.queryByRole("form", { name: "Gewicht invoeren" })).not.toBeInTheDocument();
    expect(screen.getByTestId("weight-source")).toHaveTextContent("Je gewicht komt nu uit Garmin. Een weegmoment invoeren doe je in Garmin Connect.");
    expect(screen.getByRole("region", { name: "Zelf ingevoerd" })).toBeInTheDocument();
  });

  it("saves with PUT /api/weight/manual/{date}, takes the answer, clears the kg field and says 'Opgeslagen.'", async () => {
    const answer = { ...weightManual(), latestKg: 80.4, latestDate: TODAY() };
    const put = vi.fn(() => json(answer));
    const { fetch } = await open(routes({ [`PUT /api/weight/manual/${TODAY()}`]: put }));
    await userEvent.type(kg(), "80,4");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain(`PUT /api/weight/manual/${TODAY()}`));
    expect(put).toHaveBeenCalledWith({ kg: 80.4 }, expect.any(String));
    expect(await screen.findByText("Opgeslagen.")).toBeInTheDocument();
    expect(kg().value).toBe("");
    expect(document.querySelector(".gw-latest")).toHaveTextContent("80,4");
  });

  it("a kg outside 30-300 is refused in words under the field, without a request", async () => {
    const { fetch } = await open(routes());
    await userEvent.type(kg(), "29");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Vul een gewicht in tussen 30 en 300 kg.")).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c.startsWith("PUT"))).toEqual([]);
    expect(kg()).toHaveAttribute("aria-invalid", "true");
  });

  it("400 WEIGHT_INVALID field kg: the kg word under Gewicht in kg", async () => {
    await open(routes({ [`PUT /api/weight/manual/${TODAY()}`]: json({ code: "WEIGHT_INVALID", message: "x", field: "kg" }, 400) }));
    await userEvent.type(kg(), "80");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Vul een gewicht in tussen 30 en 300 kg.")).toBeInTheDocument();
  });

  it("400 WEIGHT_INVALID field date: the date word under Datum", async () => {
    await open(routes({ [`PUT /api/weight/manual/${TODAY()}`]: json({ code: "WEIGHT_INVALID", message: "x", field: "date" }, 400) }));
    await userEvent.type(kg(), "80");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const word = await screen.findByText("Kies vandaag of een dag in de laatste 31 dagen.");
    expect(word.id).toBe("ng-date-err");
  });

  it("409 GARMIN_CONNECTED: the mode is read again (the weight now says canEnter false) and the form gives way", async () => {
    let reads = 0;
    const get = () => json(++reads === 1 ? weightManual() : { ...weightManual(), canEnter: false });
    await open(routes({ "GET /api/weight": get, [`PUT /api/weight/manual/${TODAY()}`]: problem(409, "GARMIN_CONNECTED") }));
    await userEvent.type(kg(), "80");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByRole("form", { name: "Gewicht invoeren" })).not.toBeInTheDocument());
  });

  it("B2 (E30): after that 409 the line 'Er is al een Garmin gekoppeld.' stays as an alert and /api/functions is re-read", async () => {
    let reads = 0;
    const get = () => json(++reads === 1 ? weightManual() : { ...weightManual(), canEnter: false });
    const { fetch } = await open(routes({ "GET /api/weight": get, "GET /api/functions": json(functionsAllOn()), [`PUT /api/weight/manual/${TODAY()}`]: problem(409, "GARMIN_CONNECTED") }));
    await userEvent.type(kg(), "80");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByRole("form", { name: "Gewicht invoeren" })).not.toBeInTheDocument());
    expect(screen.getByRole("alert")).toHaveTextContent("Er is al een Garmin gekoppeld.");
    expect(fetch.calls()).toContain("GET /api/functions");
  });

  it("W7: a network or unmapped error says 'Niet opgeslagen.', never the server's message", async () => {
    await open(routes({ [`PUT /api/weight/manual/${TODAY()}`]: json({ code: "SOMETHING_ELSE", message: "Internal detail 42" }, 500) }));
    await userEvent.type(kg(), "80");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen.");
    expect(document.body.textContent).not.toContain("Internal detail 42");
  });

  it("no weigh-ins yet and entering open: the first line asks for one", async () => {
    await open(routes({}, { latestKg: null, latestDate: null, avg7Kg: null, changePerWeekKg: null, goalKg: null, goalSource: null, garminGoalKg: null, points: [], canEnter: true }));
    expect(screen.getByText("Nog geen weegmomenten. Voer je gewicht in.")).toBeInTheDocument();
  });
});

describe("Gewicht: the chart without a Garmin (E42)", () => {
  it("canEnter: old Garmin expenditure is not drawn and nothing says 'verbrand'", async () => {
    const { container } = await open(routes());
    expect(container.querySelector(".ft-plot")).not.toBeNull();
    expect(container.querySelector(".ft-exp")).toBeNull();
    expect(container.querySelector(".ft-chart")?.textContent).not.toMatch(/verbrand/);
  });

  const HISTORY = "GET /api/food/target/history?weeks=8";

  it("C2 (E44): canEnter with a BODY estimate under a deficit: the line is drawn, keyed 'wat je verbrandt (geschat)', end label 'geschat …'", async () => {
    const { container } = await open(routes({ [HISTORY]: json(history(56, () => ({ source: "BODY", expenditureKcal: 2638, targetKcal: 2140 }))) }));
    expect(container.querySelector(".ft-exp")).not.toBeNull();
    expect(container.querySelector(".ft-key")).toHaveTextContent("wat je verbrandt (geschat)");
    expect(container.querySelector(".ft-key")?.textContent).not.toContain("geschat uit je lengte"); // never the ledger's sentence
    expect(container.querySelector(".ft-end-wrap")?.textContent?.replace(/\xA0/g, " ")).toBe("geschat 2.638");
    expect(container.querySelector(".ft-chart")?.textContent).not.toMatch(/verbrand \(gemiddelde\)|gem\. verbrand/);
  });

  it("C2 (E44): a BODY line that equals the target on every drawn day (rounded to 10) is not drawn and has no key entry", async () => {
    const { container } = await open(routes({ [HISTORY]: json(history(56, () => ({ source: "BODY", expenditureKcal: 2138, targetKcal: 2140 }))) }));
    expect(container.querySelector(".ft-plot")).not.toBeNull();
    expect(container.querySelector(".ft-exp")).toBeNull();
    expect(container.querySelector(".ft-k-exp")).toBeNull();
    expect(container.querySelector(".ft-chart > .ft-plot .ft-end-wrap")).toBeNull(); // the weight plot keeps its own label
    expect(container.querySelector(".ft-key")).toHaveTextContent("dagdoel");
  });

  it("C5 (E47): canEnter with ADAPTIVE days: the line is drawn with its existing words (key and end label)", async () => {
    const { container } = await open(routes({ [HISTORY]: json(history(56, () => ({ source: "ADAPTIVE", expenditureKcal: 2560 }))) }));
    expect(container.querySelector(".ft-exp")).not.toBeNull();
    expect(container.querySelector(".ft-key")).toHaveTextContent("verbrand (gemiddelde)");
    expect(container.querySelector(".ft-end-wrap")?.textContent?.replace(/\xA0/g, " ")).toBe("gem. verbrand 2.560");
  });

  it("C9: while the weight read is open the chart holds: no key that could name Garmin's calories", async () => {
    serve(routes({ "GET /api/weight": () => new Promise<Response>(() => undefined) as unknown as Response }));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 1, name: "Gewicht" });
    await act(async () => {
      await new Promise((res) => setTimeout(res, 20));
    });
    expect(container.querySelector(".ft-key")).toBeNull();
    expect(container.querySelector(".gw-skel-chart")).not.toBeNull();
  });

  it("C4 (E46): the readout joins 'zelf ingevoerd' with a no-break space and '· ', so no line starts with the dot, and the words themselves never split", async () => {
    const { container } = await open(routes());
    expect(container.querySelector(".gw-when")?.textContent).toMatch(/^\xA0· .*\S\xA0· zelf\xA0ingevoerd$/);
  });

  it("with a Garmin the chart keeps 'verbrand (gemiddelde)' and its line", async () => {
    const { container } = await open(routes({}, weight()));
    expect(container.querySelector(".ft-exp")).not.toBeNull();
    expect(container.querySelector(".ft-key")).toHaveTextContent("verbrand (gemiddelde)");
  });
});

describe("Gewicht: the list of own entries", () => {
  it("lists the MANUAL points newest first, marks a manual latest reading and leaves the GARMIN point out", async () => {
    const { container } = await open(routes());
    const list = within(screen.getByRole("region", { name: "Zelf ingevoerd" }));
    const items = list.getAllByRole("listitem").map((li) => li.textContent?.replace(/[\xA0⁠]/g, " "));
    expect(items).toHaveLength(3);
    expect(items[0]).toContain("81,0 kg");
    expect(items[2]).toContain("81,6 kg");
    expect(container.querySelector(".gw-latest")).toHaveTextContent("zelf ingevoerd");
  });

  it("Verwijderen confirms inline (Annuleren first), then DELETEs the day and reads the weight again", async () => {
    const del = vi.fn(() => new Response(null, { status: 204 }));
    let reads = 0;
    const get = () => json(++reads === 1 ? weightManual() : { ...weightManual(), points: weightManual().points.filter((p) => p.date !== TODAY() && p.date !== "2026-12-05") });
    const { fetch } = await open(routes({ "GET /api/weight": get, "DELETE /api/weight/manual/2026-12-05": del }));
    await userEvent.click(screen.getAllByRole("button", { name: /^Verwijderen: / })[0]); // newest first: 5 dec
    // B14 (E33): the confirm asks with its title and names the row as the list shows it
    const confirm = screen.getByRole("group", { name: "Dit weegmoment verwijderen?" });
    expect(confirm).toHaveAccessibleDescription(/81,0.kg/);
    expect(within(confirm).getAllByRole("button").map((b) => b.textContent)).toEqual(["Annuleren", "Verwijderen"]);
    await userEvent.click(within(confirm).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(fetch.calls()).toContain("DELETE /api/weight/manual/2026-12-05"));
    expect(await screen.findByText("Verwijderd.")).toBeInTheDocument();
  });

  it("shows the newest seven and 'Toon alle {n}' opens the rest", async () => {
    const many = Array.from({ length: 9 }, (_, i) => ({ date: `2026-11-${String(10 + i).padStart(2, "0")}`, kg: 80 + i / 10, avg7Kg: null, source: "MANUAL" as const }));
    await open(routes({}, { ...weightManual(), points: many }));
    const list = within(screen.getByRole("region", { name: "Zelf ingevoerd" }));
    expect(list.getAllByRole("listitem")).toHaveLength(7);
    await userEvent.click(list.getByRole("button", { name: "Toon alle 9" }));
    expect(list.getAllByRole("listitem")).toHaveLength(9);
  });
});
