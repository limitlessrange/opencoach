// ADR 0033 section 5.4 (design D92 "Je startdoel"): the body-data form under /food and the Eten doors to it.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { BodyForm } from "@/components/nogarmin/BodyForm";
import { TargetView } from "@/components/food/TargetView";
import { setActiveLang } from "@/lib/i18n";
import { day, history, json, plain, problem, serve, target, type Routes } from "../food/fixtures";
import { profile, weight } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";
import { ADR_DAY, foodBody, foodBodyTarget, foodNeedsBody, functionsNone, weightManual } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), search: new URLSearchParams() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: nav.push }), usePathname: () => "/food/body", useSearchParams: () => nav.search }));

beforeEach(() => {
  setActiveLang("nl");
  nav.push = vi.fn();
  nav.search = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${ADR_DAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const noWeighIn = () => ({ ...weightManual(), latestKg: null, latestDate: null, points: [], canEnter: true });
const form = (more: Routes = {}, body: unknown = { body: null }, w: unknown = weightManual()): Routes => ({ "GET /api/food/body": json(body), "GET /api/weight": json(w), ...more });
const open = async (r: Routes = form()) => {
  const fetch = serve(r);
  render(<BodyForm />);
  await screen.findByRole("form", { name: "Je startdoel" });
  return fetch;
};
const height = () => screen.getByLabelText("Lengte in cm") as HTMLInputElement;
const year = () => screen.getByLabelText("Geboortejaar") as HTMLInputElement;
const save = () => userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
const fillValid = async () => {
  await userEvent.type(height(), "178");
  await userEvent.type(year(), "1988");
  await userEvent.click(screen.getByRole("radio", { name: "Vooral zittend" }));
};

describe("Je startdoel: the form", () => {
  it("opens empty with the lede, the sex help and the privacy line; nothing is chosen", async () => {
    await open();
    expect(height().value).toBe("");
    expect(year().value).toBe("");
    expect(screen.getByText(/^Zonder Garmin weten we niet wat je verbrandt/)).toBeInTheDocument();
    expect(screen.getByText(/^Voor mannen en vrouwen rekent de formule iets anders/)).toBeInTheDocument();
    expect(screen.getByText(/^Dit blijft op de server\./)).toBeInTheDocument();
    for (const r of screen.getAllByRole("radio")) expect(r).toHaveAttribute("aria-checked", "false");
    expect(screen.queryByRole("button", { name: "Gegevens verwijderen" })).not.toBeInTheDocument();
  });

  it("an unanswered sex is sent as UNSAID (the help line promises 'het midden'), then Eten's target page opens", async () => {
    // eslint-disable-next-line @typescript-eslint/no-unused-vars -- the parameter types mock.calls[0][0]
    const put = vi.fn((_body: unknown) => json({ body: { heightCm: 178, birthYear: 1988, sex: "UNSAID", activity: "SITTING" } }));
    await open(form({ "PUT /api/food/body": put }));
    await fillValid();
    await save();
    await waitFor(() => expect(put).toHaveBeenCalled());
    expect(put.mock.calls[0][0]).toEqual({ heightCm: 178, birthYear: 1988, sex: "UNSAID", activity: "SITTING" });
    expect(nav.push).toHaveBeenCalledWith("/food/target");
  });

  it("an existing row prefills the form and ends with 'Gegevens verwijderen'", async () => {
    await open(form({}, foodBody()));
    expect(height().value).toBe("178");
    expect(year().value).toBe("1988");
    expect(screen.getByRole("radio", { name: "Zeg ik liever niet" })).toHaveAttribute("aria-checked", "true");
    expect(screen.getByRole("radio", { name: "Vooral zittend" })).toHaveAttribute("aria-checked", "true");
    expect(screen.getByRole("button", { name: "Gegevens verwijderen" })).toBeInTheDocument();
  });

  it("an empty save is refused with a word under each field and nothing is sent", async () => {
    const fetch = await open();
    await save();
    expect(await screen.findByText("Vul een lengte in tussen 120 en 230 cm.")).toBeInTheDocument();
    expect(screen.getByText("Vul een geboortejaar in waarmee je tussen 18 en 100 jaar bent.")).toBeInTheDocument();
    expect(screen.getByText("Kies hoe je op een gewone dag beweegt.")).toBeInTheDocument();
    expect(fetch.calls().some((c) => c.startsWith("PUT"))).toBe(false);
  });

  it("under 18 has its own word under Geboortejaar and sends nothing", async () => {
    const fetch = await open();
    await userEvent.type(height(), "170");
    await userEvent.type(year(), "2012");
    await userEvent.click(screen.getByRole("radio", { name: "Vooral zittend" }));
    await save();
    expect(await screen.findByText("Een dagdoel geven we vanaf 18 jaar. Bijhouden wat je eet kan wel.")).toBeInTheDocument();
    expect(fetch.calls().some((c) => c.startsWith("PUT"))).toBe(false);
  });

  it.each([
    [{ code: "BODY_INVALID", field: "heightCm" }, "Vul een lengte in tussen 120 en 230 cm."],
    [{ code: "BODY_INVALID", field: "birthYear" }, "Vul een geboortejaar in waarmee je tussen 18 en 100 jaar bent."],
    [{ code: "BODY_INVALID", field: "activity" }, "Kies hoe je op een gewone dag beweegt."],
    [{ code: "BODY_UNDER_18", field: null }, "Een dagdoel geven we vanaf 18 jaar. Bijhouden wat je eet kan wel."],
  ])("400 %j reads as its word under its field (E10) and the form stays", async (error, word) => {
    await open(form({ "PUT /api/food/body": json({ ...error, message: "x" }, 400) }));
    await fillValid();
    await save();
    expect(await screen.findByText(word)).toBeInTheDocument();
    expect(nav.push).not.toHaveBeenCalled();
  });

  it("a failed save says 'Niet opgeslagen' and keeps what was typed", async () => {
    await open(form({ "PUT /api/food/body": problem(500, "X") }));
    await fillValid();
    await save();
    expect(await screen.findByRole("alert")).toHaveTextContent(/Niet opgeslagen/);
    expect(height().value).toBe("178");
  });
});

describe("Je startdoel: the weight field", () => {
  it("is part of the form only without a weigh-in of the last 30 days, and is written before the body data", async () => {
    const order: string[] = [];
    const fetch = await open(
      form(
        {
          [`PUT /api/weight/manual/${ADR_DAY}`]: () => (order.push("weight"), json(weightManual())),
          "PUT /api/food/body": () => (order.push("body"), json(foodBody())),
        },
        { body: null },
        noWeighIn(),
      ),
    );
    await fillValid();
    await userEvent.type(screen.getByLabelText("Gewicht in kg"), "81,4");
    await save();
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/food/target"));
    expect(order).toEqual(["weight", "body"]);
    expect(fetch.calls()).toContain(`PUT /api/weight/manual/${ADR_DAY}`);
  });

  it("is not drawn with a recent weigh-in", async () => {
    await open();
    expect(screen.queryByLabelText("Gewicht in kg")).not.toBeInTheDocument();
  });

  it("is not drawn when entering is closed (canEnter false)", async () => {
    await open(form({}, { body: null }, { ...noWeighIn(), canEnter: false }));
    expect(screen.queryByLabelText("Gewicht in kg")).not.toBeInTheDocument();
  });

  it("W4/B2: 409 GARMIN_CONNECTED on the weight: the mode is re-read, the body data IS written and Dagdoel says a Garmin is linked", async () => {
    let reads = 0;
    // eslint-disable-next-line @typescript-eslint/no-unused-vars -- the parameter types mock.calls[0][0]
    const put = vi.fn((_body: unknown) => json({ body: { heightCm: 178, birthYear: 1988, sex: "UNSAID", activity: "SITTING" } }));
    const fetch = await open(
      form({
        "GET /api/weight": () => json(++reads === 1 ? noWeighIn() : { ...noWeighIn(), canEnter: false }),
        "GET /api/functions": json(functionsAllOn()),
        [`PUT /api/weight/manual/${ADR_DAY}`]: problem(409, "GARMIN_CONNECTED"),
        "PUT /api/food/body": put,
      }),
    );
    await fillValid();
    await userEvent.type(screen.getByLabelText("Gewicht in kg"), "81");
    await save();
    await waitFor(() => expect(put).toHaveBeenCalled());
    expect(put.mock.calls[0][0]).toMatchObject({ heightCm: 178, birthYear: 1988, activity: "SITTING" });
    expect(fetch.calls()).toContain("GET /api/functions");
    await waitFor(() => expect(nav.push).toHaveBeenCalledWith("/food/target?body=connected"));
  });

  it("400 WEIGHT_INVALID field kg: its word under the weight field", async () => {
    await open(form({ [`PUT /api/weight/manual/${ADR_DAY}`]: json({ code: "WEIGHT_INVALID", message: "x", field: "kg" }, 400) }, { body: null }, noWeighIn()));
    await fillValid();
    await userEvent.type(screen.getByLabelText("Gewicht in kg"), "81");
    await save();
    expect(await screen.findByText("Vul een gewicht in tussen 30 en 300 kg.")).toBeInTheDocument();
  });
});

describe("Je startdoel: removing", () => {
  it("'Gegevens verwijderen' confirms inline, DELETEs and lands on Dagdoel with the removed notice", async () => {
    const del = vi.fn(() => new Response(null, { status: 204 }));
    await open(form({ "DELETE /api/food/body": del }, foodBody()));
    await userEvent.click(screen.getByRole("button", { name: "Gegevens verwijderen" }));
    expect(del).not.toHaveBeenCalled();
    await userEvent.click(within(screen.getByRole("group", { name: "Gegevens verwijderen" })).getByRole("button", { name: "Gegevens verwijderen" }));
    await waitFor(() => expect(del).toHaveBeenCalled());
    expect(nav.push).toHaveBeenCalledWith("/food/target?body=removed");
  });
});

describe("Eten: the BODY target and the doors (section 5.4)", () => {
  const HISTORY = "GET /api/food/target/history?weeks=8";
  const routes = (d: unknown): Routes => ({ "GET /api/food": json(d), [HISTORY]: json(history()), "GET /api/coach/profile": json(profile()), "GET /api/weight": json(weight()) });
  const ready = async () => {
    const lede = await screen.findByRole("heading", { level: 1 });
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    return lede;
  };

  it("targetNeeds BODY: the none line asks for height, age and weight and 'Startdoel instellen' opens the form", async () => {
    serve(routes(foodNeedsBody()));
    render(<TargetView />);
    await ready();
    expect(screen.getByText(/^Zonder Garmin schatten we je startdoel uit je lengte, leeftijd en gewicht/)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Startdoel instellen" })).toHaveAttribute("href", "/food/body");
  });

  it("targetNeeds WEIGHT: the weight line says what is missing, with the same door", async () => {
    serve(routes({ ...foodNeedsBody(), targetNeeds: "WEIGHT" }));
    render(<TargetView />);
    await ready();
    expect(screen.getByText("Voor je startdoel is een gewicht van de laatste 30 dagen nodig.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Startdoel instellen" })).toHaveAttribute("href", "/food/body");
  });

  it("B1 (E29): a BODY target is named, with a door back into the form called 'Gegevens voor je startdoel' (fn.bodyData)", async () => {
    serve(routes(foodBodyTarget()));
    render(<TargetView />);
    plain((await ready()).textContent);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("2.140 kcal");
    expect(screen.getByRole("link", { name: "Gegevens voor je startdoel" })).toHaveAttribute("href", "/food/body");
    expect(screen.queryByRole("link", { name: "Je startdoel" })).not.toBeInTheDocument(); // the title is the form's only
    expect(screen.queryByRole("link", { name: "Startdoel instellen" })).not.toBeInTheDocument();
  });

  it("B2: back on Dagdoel after the form's 409 the line 'Er is al een Garmin gekoppeld.' is an alert and the param goes", async () => {
    nav.search = new URLSearchParams("body=connected");
    const replace = vi.spyOn(window.history, "replaceState");
    serve(routes(foodBodyTarget()));
    render(<TargetView />);
    await ready();
    expect(screen.getByRole("alert")).toHaveTextContent("Er is al een Garmin gekoppeld.");
    expect(replace).toHaveBeenCalled(); // W10: a reload does not show the line again
    expect(String(replace.mock.calls[0][2])).not.toContain("body=");
    replace.mockRestore();
  });

  // E46 (O3 fix 2 C4): "1.200 kcal" is one unbreakable run in every floor line
  const FLOOR = "Lager dan je ondergrens gaat je dagdoel nooit: niet onder wat je in rust verbrandt volgens Garmin en nooit onder 1.200\xA0kcal.";
  const FLOOR_BODY = "Lager dan je ondergrens gaat je dagdoel nooit: niet onder wat je in rust verbrandt, geschat uit je lengte, leeftijd en gewicht, en nooit onder 1.200\xA0kcal.";
  const FLOOR_NONE = "Lager dan 1.200\xA0kcal gaat je dagdoel nooit.";
  /** The ADR fixture with `floorBasis` as given; `undefined` removes the field (an older server). */
  const withBasis = (basis: string | null | undefined) => {
    const t = foodBodyTarget();
    const target: Record<string, unknown> = { ...t.target };
    if (basis === undefined) delete target.floorBasis;
    else target.floorBasis = basis;
    return { ...t, target };
  };
  /** The Zo leert het section's paragraphs, exact text (no-break spaces kept). */
  const learnLines = () => [...document.querySelectorAll(".ft-learn p")].map((p) => p.textContent);

  // O3 fix 2 W9: this case failed on CI only. Its third row rendered the ADR fixture as "a server without floorBasis", but
  // the backend's 93db9dbc (merged beside the web fix round) regenerated food-body-target.json WITH `floorBasis: "BODY"`, so
  // the row drew the BODY line. Locally the web branch still had the old fixture. Each row now states its own field.
  it("B3 (E35): the floor line follows target.floorBasis: GARMIN, BODY, NONE, and a missing field keeps target.floorNote", async () => {
    const cases: [unknown, string][] = [
      [withBasis("GARMIN"), FLOOR],
      [withBasis("BODY"), FLOOR_BODY],
      [withBasis("NONE"), FLOOR_NONE],
      [withBasis(undefined), FLOOR],
    ];
    for (const [d, line] of cases) {
      serve(routes(d));
      const view = render(<TargetView />);
      await ready();
      await waitFor(() => expect(learnLines()).toContain(line));
      view.unmount();
    }
  });

  it("C6 (E48): a stored day (floorBasis null) says target.floorNote with a connected Garmin and no floor line without one", async () => {
    serve(routes(withBasis(null))); // weight() is a connected person's (canEnter false)
    const view = render(<TargetView />);
    await ready();
    await waitFor(() => expect(learnLines()).toContain(FLOOR));
    view.unmount();
    serve({ ...routes(withBasis(null)), "GET /api/weight": json(weightManual()) }); // canEnter: true
    render(<TargetView />);
    await ready();
    await waitFor(() => expect(document.querySelector(".ft-learn")).not.toBeNull());
    await act(async () => {
      await new Promise((r) => setTimeout(r, 30));
    });
    expect(learnLines().filter((l) => l?.includes("1.200"))).toEqual([]);
  });

  it("B3 (E35/E46): without a connected Garmin the weight line points to Gewicht, says the frequency only in the grip line, never Garmin Connect", async () => {
    serve({ ...routes(foodBodyTarget()), "GET /api/weight": json(weightManual()) }); // canEnter: true
    render(<TargetView />);
    await ready();
    expect(await screen.findByText("Daarvoor is ook je gewicht nodig: vul je weegmomenten in bij Gewicht.")).toBeInTheDocument();
    expect(document.body.textContent).not.toContain("Garmin Connect");
    expect(document.querySelector(".ft-learn")?.textContent?.match(/een keer per week/g)).toHaveLength(1); // C4: said once
  });

  it("C9: while the weight read is open (the mode unknown) no line or key names Garmin; the lines come with the answer", async () => {
    let answer: (r: Response) => void = () => undefined;
    serve({ ...routes(withBasis(null)), "GET /api/weight": () => new Promise<Response>((r) => (answer = r)) as unknown as Response });
    render(<TargetView />);
    await ready();
    expect(document.body.textContent).not.toMatch(/Garmin|verbrand \(gemiddelde\)/);
    expect(document.querySelector(".ft-history .ft-key")).toBeNull(); // the chart holds
    await act(async () => answer(json(weightManual())));
    expect(await screen.findByText("Daarvoor is ook je gewicht nodig: vul je weegmomenten in bij Gewicht.")).toBeInTheDocument();
    expect(document.body.textContent).not.toMatch(/Garmin|verbrand \(gemiddelde\)/);
  });

  it("C9: a failed weight read asks /api/functions; a NONE answer gives the Gewicht words, never Garmin's", async () => {
    const fetch = serve({ ...routes(foodBodyTarget()), "GET /api/weight": problem(500, "X"), "GET /api/functions": json(functionsNone()) });
    render(<TargetView />);
    await ready();
    expect(await screen.findByText("Daarvoor is ook je gewicht nodig: vul je weegmomenten in bij Gewicht.")).toBeInTheDocument();
    expect(fetch.calls()).toContain("GET /api/functions");
    expect(document.body.textContent).not.toContain("Garmin Connect");
  });

  it("B3: with a Garmin the weight line keeps Garmin Connect", async () => {
    serve(routes(foodBodyTarget()));
    render(<TargetView />);
    await ready();
    expect(screen.getByText(/van je weegschaal of zelf ingevuld in Garmin Connect/)).toBeInTheDocument();
  });

  it("an unknown target source (a newer server) reads as NONE: no ledger, no word that is missing", async () => {
    serve(routes(day({ target: target({ source: "SOMETHING_NEW" as never }) })));
    render(<TargetView />);
    await ready();
    expect(document.querySelector(".ft-row")).toBeNull();
    expect(document.body.textContent).not.toMatch(/undefined|SOMETHING_NEW/);
  });

  it("back from the form after a delete, the removed notice shows once", async () => {
    nav.search = new URLSearchParams("body=removed");
    window.history.replaceState(null, "", "/food/target?body=removed");
    serve(routes(foodNeedsBody()));
    render(<TargetView />);
    await ready();
    expect(screen.getByRole("status", { name: "" })).toHaveTextContent("Verwijderd. Zonder deze gegevens is er geen startdoel.");
    // W10: the param is stripped once shown, so a reload or Back does not say it again
    expect(window.location.search).toBe("");
    expect(window.location.pathname).toBe("/food/target");
  });
});
