// ADR 0033 section 3.5 and 3.6 (D93): Instellingen > Functies. The switch rows with their consequence and reason lines, a tap that
// saves and re-reads, a failed save that returns the switch, the coach row, the startdoel door, the Garmin block (NONE, PENDING,
// the 409), and the root row's value.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it } from "vitest";
import { FunctionsSettings, whyLine } from "@/components/settings/FunctionsSettings";
import { FunctionsGroup } from "@/components/settings/SettingsGroups";
import type { FunctionsView } from "@/lib/api";
import { refreshFunctions, useFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { foodBody } from "../nogarmin/fixtures";
import { json, problem, serve, type Routes } from "../week/fixtures";
import { functionsAllOn, functionsEvidence, functionsFound, functionsNone, functionsNoneKnown, functionsPending, withOff } from "./fixtures";

const O = () => dictionaries.en.onboarding.words;
const row = (name: string) => screen.getByRole("switch", { name });
const word = (key: keyof ReturnType<typeof O>): string => O()[key];

/** Stateful server: GET answers `view`; PUT /api/functions/{name} flips it (like the real one) unless `put` says otherwise. */
function server(initial: FunctionsView, over: Routes = {}) {
  const state = { view: initial, puts: [] as { path: string; body: unknown }[] };
  const fetch = serve({
    "GET /api/functions": () => json(state.view),
    "GET /api/food/body": json({ body: null }),
    ...["week", "food", "weight"].reduce<Routes>((acc, fn) => {
      acc[`PUT /api/functions/${fn}`] = (body, path) => {
        state.puts.push({ path, body });
        const on = (body as { on: boolean }).on;
        state.view = { ...state.view, [fn]: { on, why: null }, onCount: state.view.onCount + (on ? 1 : -1) };
        return json(state.view);
      };
      return acc;
    }, {}),
    ...over,
  });
  return { state, fetch };
}

const open = async (view: FunctionsView, over: Routes = {}) => {
  const s = server(view, over);
  render(<FunctionsSettings />);
  await screen.findByText(word("fn.settings.lede"));
  return s;
};

beforeEach(() => localStorage.clear());

describe("the page", () => {
  it("is the lede, four switch rows (Energie last), the coach row and the notify footnote, in that order, with no ink button", async () => {
    await open(functionsAllOn());
    const text = document.querySelector(".fn-page")?.textContent ?? "";
    const at = (s: string) => text.indexOf(s);
    const places = [at(word("fn.settings.lede")), at(word("fn.week")), at(word("fn.food")), at(word("fn.weight")), at(dictionaries.en.energy.words["fn.energy"]), at(word("coach.name")), at(word("fn.settings.notify"))];
    expect(Math.min(...places)).toBeGreaterThanOrEqual(0); // a missing word (-1) must not pass as "first"
    expect(places).toEqual([...places].sort((a, b) => a - b));
    expect(screen.getAllByRole("switch")).toHaveLength(4); // Energie is off: no start row under it
    expect(document.querySelector(".wk-primary")).toBeNull();
  });

  it("names each state's price: the on line in ink2 and the off line in ink, both in the DOM (the row never changes height)", async () => {
    await open(withOff("food"));
    const eten = row(word("fn.food"));
    expect(eten).not.toBeChecked();
    const shown = document.querySelector('.nf-cons-t[data-shown="true"]');
    expect(shown?.textContent).toBeTruthy();
    const cons = Array.from(document.querySelectorAll(".nf-cons")).map((c) => Array.from(c.children).map((x) => x.textContent));
    expect(cons).toContainEqual([word("fn.food.on"), word("fn.food.off")]);
    // spoken: only the shown text is described (the other one is aria-hidden)
    const hidden = Array.from(document.querySelectorAll('.nf-cons-t[aria-hidden="true"]')).map((x) => x.textContent);
    expect(hidden).toContain(word("fn.food.on"));
  });

  it("the coach row leads to the coach page and says Aan or Uit", async () => {
    await open(functionsAllOn());
    expect(screen.getByRole("link", { name: new RegExp(`${word("coach.name")}.*${word("fn.coach.on")}`) })).toHaveAttribute("href", "/settings/coach");
  });

  it("the coach row says Uit when the coach is off", async () => {
    await open(functionsAllOn({ coach: { on: false }, onCount: 3 }));
    expect(screen.getByRole("link", { name: new RegExp(`${word("coach.name")}.*${word("fn.coach.off")}`) })).toHaveAttribute("href", "/settings/coach");
  });

  it("uses the no-Garmin consequence lines for Eten and Gewicht when the mode is not CONNECTED", async () => {
    await open(functionsNone());
    const cons = Array.from(document.querySelectorAll(".nf-cons")).map((c) => Array.from(c.children).map((x) => x.textContent));
    expect(cons).toContainEqual([word("fn.food.on.noGarmin"), word("fn.food.off")]);
    expect(cons).toContainEqual([word("fn.weight.on.noGarmin"), word("fn.weight.off")]);
    expect(cons).toContainEqual([word("fn.week.on"), word("fn.week.off")]); // Weekplan has no variant
  });

  it("while it loads: static bands, no shimmer line; a failed read: settings.loadError and a retry", async () => {
    serve({ "GET /api/functions": problem(500, "X") });
    render(<FunctionsSettings />);
    expect(await screen.findByText(dictionaries.en.week.words["settings.loadError"])).toBeInTheDocument();
    serve({ "GET /api/functions": json(functionsAllOn()) });
    await userEvent.click(screen.getByRole("button", { name: dictionaries.en.home.retry }));
    expect(await screen.findByText(word("fn.settings.lede"))).toBeInTheDocument();
  });
});

describe("the reason line (section 3.6)", () => {
  it.each<[string, () => FunctionsView, "week" | "food" | "weight", () => string | null]>([
    ["FOOD_DAYS", functionsEvidence, "food", () => word("fn.why.FOOD_DAYS").replace("{n}", "19")],
    ["FOUND (food)", functionsFound, "food", () => word("fn.why.FOUND.food").replace("{n}", "12")],
    ["WEIGHT_NONE", functionsFound, "weight", () => word("fn.why.WEIGHT_NONE")],
    ["WAITING", functionsEvidence, "weight", () => word("fn.why.WAITING")],
    ["FOOD_NONE", functionsNoneKnown, "food", () => word("fn.why.FOOD_NONE")],
    ["NO_KEY", functionsPending, "food", () => word("fn.why.NO_KEY")],
    ["null", () => functionsAllOn(), "week", () => null],
  ])("%s", (_code, make, fn, expected) => {
    expect(whyLine(O(), fn, make()[fn])).toBe(expected());
  });

  it("is absent (no third line) when `why` is null", async () => {
    await open(functionsAllOn());
    expect(document.querySelector(".nf-reason")).toBeNull();
  });

  it("shows FOUND with its count on an off Eten row", async () => {
    await open(functionsFound());
    expect(screen.getByText(O()["fn.why.FOUND.food"].replace("{n}", "12"))).toBeInTheDocument();
    expect(screen.getByText(word("fn.why.WEIGHT_NONE"))).toBeInTheDocument();
  });

  it("uses the singular for one weigh-in", () => {
    expect(whyLine(O(), "weight", { on: true, why: { code: "WEIGH_INS", n: 1 } })).toBe(word("fn.why.WEIGH_INS.one"));
    expect(whyLine(O(), "weight", { on: true, why: { code: "WEIGH_INS", n: 11 } })).toBe(word("fn.why.WEIGH_INS").replace("{n}", "11"));
    expect(whyLine(O(), "weight", { on: false, why: { code: "FOUND", n: 1 } })).toBe(word("fn.why.FOUND.weight.one"));
  });

  it("describes the switch by both lines (two aria-describedby ids)", async () => {
    await open(functionsFound());
    const ids = (row(word("fn.food")).getAttribute("aria-describedby") ?? "").split(" ");
    expect(ids).toHaveLength(2);
    expect(document.getElementById(ids[1])?.textContent).toBe(O()["fn.why.FOUND.food"].replace("{n}", "12"));
  });
});

describe("a switch saves on tap", () => {
  it("sends {on: false}, takes the 200 body as the view (no follow-up GET), shows the result line under that row", async () => {
    const { state, fetch } = await open(functionsAllOn());
    await userEvent.click(row(word("fn.food")));
    expect(await screen.findByText(word("fn.done.food.off"))).toBeInTheDocument();
    expect(state.puts).toEqual([{ path: "/api/functions/food", body: { on: false } }]);
    expect(row(word("fn.food"))).not.toBeChecked();
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1); // only the page's own first read (E58)
  });

  it("turning it on again says so, and the newest result replaces the last", async () => {
    await open(withOff("food"));
    await userEvent.click(row(word("fn.weight")));
    expect(await screen.findByText(word("fn.done.weight.off"))).toBeInTheDocument();
    await userEvent.click(row(word("fn.food")));
    expect(await screen.findByText(word("fn.done.food.on"))).toBeInTheDocument();
    expect(screen.queryByText(word("fn.done.weight.off"))).not.toBeInTheDocument();
    expect(row(word("fn.food"))).toBeChecked();
  });

  it.each([
    ["500", () => problem(500, "X")],
    ["a network failure", () => new Error("offline")],
  ])("%s: the switch returns, fn.saveFailed and fn.retry appear, nothing is claimed saved", async (_name, answer) => {
    const { state } = await open(functionsAllOn(), { "PUT /api/functions/week": () => answer() });
    await userEvent.click(row(word("fn.week")));
    expect(await screen.findByText(word("fn.saveFailed"), { exact: false })).toBeInTheDocument();
    expect(row(word("fn.week"))).toBeChecked(); // returned to what the server has
    expect(screen.queryByText(word("fn.done.week.off"))).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: word("fn.retry") })).toBeInTheDocument();
    expect(state.view.week.on).toBe(true);
  });

  it("the retry sends the same change again and then says it is done", async () => {
    let fail = true;
    const { state } = await open(functionsAllOn(), {
      "PUT /api/functions/week": (body) => {
        if (fail) return problem(500, "X");
        state.view = { ...state.view, week: { on: (body as { on: boolean }).on, why: null } };
        return json(state.view);
      },
    });
    await userEvent.click(row(word("fn.week")));
    const retry = await screen.findByRole("button", { name: word("fn.retry") });
    fail = false;
    await userEvent.click(retry);
    expect(await screen.findByText(word("fn.done.week.off"))).toBeInTheDocument();
    expect(state.view.week.on).toBe(false);
  });

  it("the switch holds its new position while the save runs", async () => {
    let answer: (r: Response) => void = () => undefined;
    await open(functionsAllOn(), { "PUT /api/functions/food": () => new Promise<Response>((r) => (answer = r)) as unknown as Response });
    await userEvent.click(row(word("fn.food")));
    expect(row(word("fn.food"))).not.toBeChecked();
    await act(async () => answer(json(withOff("food"))));
  });

  it("the change reaches every reader of the shared store (the shell's tabs) after the write", async () => {
    const Probe = () => <p data-testid="probe">{JSON.stringify(useFunctions().flags)}</p>;
    server(functionsAllOn());
    render(
      <>
        <Probe />
        <FunctionsSettings />
      </>,
    );
    await screen.findByText(word("fn.settings.lede"));
    expect(screen.getByTestId("probe")).toHaveTextContent('"food":true');
    await userEvent.click(row(word("fn.food")));
    await screen.findByText(word("fn.done.food.off"));
    expect(screen.getByTestId("probe")).toHaveTextContent('"food":false');
  });
});

describe("the startdoel door (fn.bodyData)", () => {
  const door = () => screen.queryByRole("link", { name: word("fn.bodyData") });

  it("is there with Eten on and no Garmin", async () => {
    await open(functionsNone());
    expect(door()).toHaveAttribute("href", "/food/body");
  });

  it("is there with Eten on, a Garmin and a body row", async () => {
    await open(functionsAllOn(), { "GET /api/food/body": json(foodBody()) });
    await waitFor(() => expect(door()).not.toBeNull());
  });

  it("is not there with a Garmin and no body row", async () => {
    await open(functionsAllOn());
    await act(async () => undefined);
    expect(door()).toBeNull();
  });

  it("is not there with Eten off, whatever the mode", async () => {
    await open({ ...functionsNone(), food: { on: false, why: null } });
    expect(door()).toBeNull();
  });

  it("sits directly under the Eten row", async () => {
    await open(functionsNone());
    const eten = row(word("fn.food")).closest(".fn-item") as HTMLElement;
    expect(within(eten).getByRole("link", { name: word("fn.bodyData") })).toBeInTheDocument();
  });
});

describe("the Garmin block", () => {
  it("CONNECTED: none", async () => {
    await open(functionsAllOn());
    expect(screen.queryByText(word("fn.connectGarmin"))).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: word("fn.noGarminAnswer") })).not.toBeInTheDocument();
  });

  it("NONE: the line and the door to Garmin, no answer button", async () => {
    await open(functionsNone());
    expect(screen.getByText(word("fn.noGarmin"))).toBeInTheDocument();
    expect(screen.getByRole("link", { name: word("fn.connectGarmin") })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: word("fn.noGarminAnswer") })).not.toBeInTheDocument();
  });

  it("PENDING: fn.why.NO_KEY, the door and the plain button, without a confirmation", async () => {
    await open(functionsPending());
    // E53: the two rows say why they are off; the block has no lead line of its own (it was three times the same sentence)
    expect(screen.getAllByText(word("fn.why.NO_KEY"))).toHaveLength(2);
    expect(document.querySelector(".fn-garmin .fn-lede")).toBeNull();
    expect(screen.getByRole("region", { name: word("garmin.name") })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: word("fn.connectGarmin") })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: word("fn.noGarminAnswer") })).toBeInTheDocument();
  });

  it("the answer writes NO, re-reads, and the block becomes the NONE block, announced politely", async () => {
    const { state } = await open(functionsPending(), {
      "PUT /api/functions/garmin": (body) => {
        state.puts.push({ path: "/api/functions/garmin", body });
        state.view = functionsNone();
        return json(state.view);
      },
    });
    await userEvent.click(screen.getByRole("button", { name: word("fn.noGarminAnswer") }));
    expect(await screen.findByText(word("fn.noGarmin"), { selector: ".fn-lede" })).toBeInTheDocument();
    expect(state.puts).toEqual([{ path: "/api/functions/garmin", body: { answer: "NO" } }]);
    expect(screen.queryByRole("button", { name: word("fn.noGarminAnswer") })).not.toBeInTheDocument();
    const live = document.querySelector('.ui-sr[role="status"]');
    expect(live?.textContent).toBe(word("fn.noGarmin"));
  });

  it("409 GARMIN_CONNECTED: the re-read answers CONNECTED, the Garmin block goes and fn.error.GARMIN_CONNECTED stays (B2)", async () => {
    const { state, fetch } = await open(functionsPending(), {
      "PUT /api/functions/garmin": () => {
        state.view = functionsAllOn(); // a key is stored: the mode is CONNECTED, as the real server answers the re-read
        return problem(409, "GARMIN_CONNECTED");
      },
    });
    await userEvent.click(screen.getByRole("button", { name: word("fn.noGarminAnswer") }));
    expect(await screen.findByText(word("fn.error.GARMIN_CONNECTED"))).toBeInTheDocument();
    await waitFor(() => expect(document.querySelector(".fn-garmin")).toBeNull()); // the block is gone ...
    expect(screen.getByText(word("fn.error.GARMIN_CONNECTED"))).toBeInTheDocument(); // ... the line is not
    expect(fetch.calls().filter((c) => c === "GET /api/functions").length).toBeGreaterThanOrEqual(2);
  });

  it.each([
    ["a 500", () => problem(500, "BOOM")],
    ["a network error", () => new Error("offline")],
    ["a 200 whose body is not the view", () => json({ ok: true })],
  ])("E58: the answer-no PUT failing with %s sends one GET (the server may have stored it) and says garmin-failed", async (_name, failure) => {
    const { fetch } = await open(functionsPending(), { "PUT /api/functions/garmin": failure as () => Response });
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: word("fn.noGarminAnswer") }));
    await waitFor(() => expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(2));
    expect(await screen.findByText(word("fn.saveFailed"))).toBeInTheDocument();
  });

  it("the Garmin door goes to /settings#garmin (E55)", async () => {
    await open(functionsNone());
    expect(screen.getByRole("link", { name: word("fn.connectGarmin") })).toHaveAttribute("href", "/settings#garmin");
  });
});

describe("the root row (D93)", () => {
  it("says '3 van 5 aan' from onCountAll (Energie counts) once the shared read has answered", async () => {
    serve({ "GET /api/functions": json(functionsAllOn({ onCount: 4, onCountAll: 3 })) });
    render(<FunctionsGroup />);
    expect(screen.queryByText(/of 5 on/)).not.toBeInTheDocument();
    await act(async () => {
      await refreshFunctions();
    });
    expect(await screen.findByText("3 of 5 on")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Functions/i })).toHaveAttribute("href", "/settings/functies");
  });

  it("is drawn with an empty value when the read failed (every user gets the row)", async () => {
    serve({ "GET /api/functions": problem(500, "X") });
    render(<FunctionsGroup />);
    await act(async () => {
      await refreshFunctions();
    });
    expect(screen.getByRole("link", { name: /Functions/i })).toHaveAttribute("href", "/settings/functies");
    expect(screen.queryByText(/of 4 on/)).not.toBeInTheDocument();
  });
});
