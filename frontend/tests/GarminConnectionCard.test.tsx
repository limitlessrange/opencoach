import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GarminConnectionCard, TOKEN_URL } from "@/components/GarminConnectionCard";
import { T } from "@/lib/i18n";
import { GENERIC_KEY_ERROR, type GarminConnection } from "@/lib/api";

const FAKE_KEY = "FAKE-KEY-7f3a9c1e-unique-d41d8cd9";

const NOT_CONNECTED: GarminConnection = {
  state: "NOT_CONNECTED",
  source: null,
  managedByEnvironment: false,
  keySetAt: null,
  expiresOn: null,
  daysUntilExpiry: null,
  rejectedAt: null,
  rejectedReason: null,
};
const CONNECTED: GarminConnection = {
  ...NOT_CONNECTED,
  state: "CONNECTED",
  source: "KEY_FILE",
  keySetAt: "2026-11-01T10:00:00Z",
  expiresOn: "2027-02-01",
  daysUntilExpiry: 75,
};

type Handler = (init?: RequestInit) => Response | Promise<Response>;

/** Routes fetch by "METHOD path". Unlisted calls fail the test. */
function stubApi(routes: Record<string, Handler>) {
  const fn = vi.fn(async (url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const h = routes[key];
    if (!h) throw new Error(`unexpected fetch ${key}`);
    return h(init);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status });
const conn = (c: GarminConnection) => () => json(200, c);

let consoleSpies: ReturnType<typeof vi.spyOn>[];

beforeEach(() => {
  consoleSpies = (["log", "info", "warn", "error", "debug"] as const).map((m) =>
    vi.spyOn(console, m).mockImplementation(() => {}),
  );
  localStorage.clear();
  sessionStorage.clear();
});
afterEach(() => vi.restoreAllMocks());

function keyInput() {
  return screen.getByLabelText("Garmin Personal API key") as HTMLInputElement;
}

async function renderCard(c: GarminConnection, onChanged = vi.fn()) {
  stubApi({ "GET /api/garmin/connection": conn(c) });
  render(<GarminConnectionCard onChanged={onChanged} />);
  await screen.findByRole("heading", { name: "Garmin connection" });
  await waitFor(() => expect(screen.queryByText(/Loading/)).not.toBeInTheDocument());
  return onChanged;
}

describe("connection states", () => {
  it("not connected: says so and shows the form", async () => {
    await renderCard(NOT_CONNECTED);
    expect(screen.getByText("Garmin: not connected")).toBeInTheDocument();
    expect(keyInput()).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Remove key" })).not.toBeInTheDocument();
  });

  it("connected: shows source, set time and expiry date, no form until Replace", async () => {
    await renderCard(CONNECTED);
    expect(screen.getByText(/^Garmin: connected/)).toBeInTheDocument();
    expect(screen.getByText("Key file")).toBeInTheDocument();
    expect(screen.getByText("2027-02-01")).toBeInTheDocument();
    expect(screen.queryByLabelText("Garmin Personal API key")).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Replace key" }));
    expect(keyInput()).toBeInTheDocument();
  });

  it("connected without expiry date: no Expires row", async () => {
    await renderCard({ ...CONNECTED, expiresOn: null, daysUntilExpiry: null });
    expect(screen.queryByText("Expires")).not.toBeInTheDocument();
  });

  it("invalid: prominent alert plus replace form", async () => {
    await renderCard({ ...CONNECTED, state: "INVALID", rejectedReason: "401 from Garmin" });
    expect(screen.getByRole("alert")).toHaveTextContent("Garmin rejected the key");
    expect(screen.getByRole("button", { name: "Replace key" })).toBeInTheDocument();
    expect(keyInput()).toBeInTheDocument();
  });

  it("expired: prominent alert plus replace form, no extra warning", async () => {
    await renderCard({ ...CONNECTED, state: "EXPIRED", daysUntilExpiry: -3 });
    expect(screen.getByRole("alert")).toHaveTextContent("The key has expired");
    expect(screen.getByRole("button", { name: "Replace key" })).toBeInTheDocument();
    expect(screen.queryByText(/expired 3 days ago/)).not.toBeInTheDocument();
  });

  it("environment-managed: shows the notice and hides replace/remove/form", async () => {
    await renderCard({ ...CONNECTED, source: "ENVIRONMENT", managedByEnvironment: true });
    expect(screen.getByText(T().settings.connection.managed)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Replace key/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Remove key/ })).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Garmin Personal API key")).not.toBeInTheDocument();
  });

  it("backend unreachable on load: shows an error and Retry", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("fetch failed")));
    render(<GarminConnectionCard onChanged={() => {}} />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Can't reach the server. Try again in a moment.");
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();
  });
});

describe("expiry warning", () => {
  it("14 days: warns", async () => {
    await renderCard({ ...CONNECTED, daysUntilExpiry: 14 });
    expect(screen.getByText("This key expires in 14 days.")).toBeInTheDocument();
  });

  it("15 days: no warning", async () => {
    await renderCard({ ...CONNECTED, daysUntilExpiry: 15 });
    expect(screen.queryByText(/This key expires/)).not.toBeInTheDocument();
  });

  it("0 days: still valid, warns that it expires today", async () => {
    await renderCard({ ...CONNECTED, daysUntilExpiry: 0 });
    expect(screen.getByText("This key expires today.")).toBeInTheDocument();
  });

  it("null: no warning", async () => {
    await renderCard({ ...CONNECTED, daysUntilExpiry: null, expiresOn: null });
    expect(screen.queryByText(/This key expires/)).not.toBeInTheDocument();
  });
});

describe("form", () => {
  it("has the hardened input attributes, a date field and a safe external link", async () => {
    await renderCard(NOT_CONNECTED);
    const input = keyInput();
    expect(input).toHaveAttribute("type", "password");
    expect(input).toHaveAttribute("autocomplete", "new-password");
    expect(input).toHaveAttribute("spellcheck", "false");
    expect(input.getAttribute("name")).not.toBe("password");
    expect(screen.getByLabelText("Expiry date (optional)")).toHaveAttribute("type", "date");
    const link = screen.getByRole("link", { name: /Garmin Connect settings/ });
    expect(link).toHaveAttribute("href", TOKEN_URL);
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
    expect(
      screen.getByText(/Garmin shows the key once; choose how long it stays valid \(30\/90 days, 6 months, 1\s+year\)\./),
    ).toBeInTheDocument();
  });

  it("success: PUTs JSON, clears the input, refreshes, offers first sync", async () => {
    let current = NOT_CONNECTED;
    const fetchMock = stubApi({
      "GET /api/garmin/connection": () => json(200, current),
      "PUT /api/garmin/key": () => {
        current = CONNECTED;
        return json(200, CONNECTED);
      },
      "POST /api/sync": () => json(202, { result: "STARTED" }),
    });
    const onChanged = vi.fn();
    render(<GarminConnectionCard onChanged={onChanged} />);
    await screen.findByLabelText("Garmin Personal API key");
    fireEvent.change(keyInput(), { target: { value: FAKE_KEY } });
    fireEvent.change(screen.getByLabelText("Expiry date (optional)"), {
      target: { value: "2027-02-01" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save key" }));

    expect(await screen.findByText("Key saved.")).toBeInTheDocument();
    const put = fetchMock.mock.calls.find(([, i]) => i?.method === "PUT")!;
    expect(JSON.parse(put[1]!.body as string)).toEqual({ apiKey: FAKE_KEY, expiresOn: "2027-02-01" });
    expect(put[0]).not.toContain(FAKE_KEY);
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText(/^Garmin: connected/)).toBeInTheDocument();
    expect(document.body.innerHTML).not.toContain(FAKE_KEY);

    fireEvent.click(screen.getByRole("button", { name: "Start first sync" }));
    expect(await screen.findByText("Sync started.")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith("/api/sync", { method: "POST" });
    expect(onChanged).toHaveBeenCalledTimes(2);
  });

  it("clears the input after a failed save", async () => {
    stubApi({
      "GET /api/garmin/connection": conn(NOT_CONNECTED),
      "PUT /api/garmin/key": () => json(422, { code: "KEY_REJECTED", detail: FAKE_KEY }),
    });
    render(<GarminConnectionCard onChanged={() => {}} />);
    await screen.findByLabelText("Garmin Personal API key");
    fireEvent.change(keyInput(), { target: { value: FAKE_KEY } });
    expect(keyInput().value).toBe(FAKE_KEY);
    fireEvent.click(screen.getByRole("button", { name: "Save key" }));
    expect(await screen.findByText("Garmin rejected this key")).toBeInTheDocument();
    await waitFor(() => expect(keyInput().value).toBe(""));
    expect(document.body.innerHTML).not.toContain(FAKE_KEY);
  });

  it("disables submit while the request is in flight", async () => {
    let resolve!: (r: Response) => void;
    stubApi({
      "GET /api/garmin/connection": conn(NOT_CONNECTED),
      "PUT /api/garmin/key": () => new Promise<Response>((r) => (resolve = r)),
    });
    render(<GarminConnectionCard onChanged={() => {}} />);
    await screen.findByLabelText("Garmin Personal API key");
    fireEvent.change(keyInput(), { target: { value: FAKE_KEY } });
    fireEvent.click(screen.getByRole("button", { name: "Save key" }));
    expect(await screen.findByRole("button", { name: "Saving…" })).toBeDisabled();
    resolve(json(422, { code: "KEY_REJECTED" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Save key" })).toBeInTheDocument());
  });
});

describe("error messages", () => {
  const cases: [string, number, unknown, string | RegExp][] = [
    ["422 KEY_REJECTED", 422, { code: "KEY_REJECTED" }, "Garmin rejected this key"],
    [
      "502 GARMIN_UNREACHABLE",
      502,
      { code: "GARMIN_UNREACHABLE" },
      "Garmin could not be reached, the key was not saved",
    ],
    ["400 INVALID_FORMAT", 400, { code: "INVALID_FORMAT" }, /invalid format/],
    ["409 MANAGED_BY_ENVIRONMENT", 409, { code: "MANAGED_BY_ENVIRONMENT" }, /managed by the environment variable/],
    ["403 ORIGIN_NOT_ALLOWED", 403, { code: "ORIGIN_NOT_ALLOWED" }, GENERIC_KEY_ERROR],
    ["415 UNSUPPORTED_MEDIA_TYPE", 415, { code: "UNSUPPORTED_MEDIA_TYPE" }, GENERIC_KEY_ERROR],
    ["proxy 502 without code", 502, { title: "Backend unreachable" }, /Can't reach the server/],
  ];

  it.each(cases)("save: %s", async (_name, status, body, expected) => {
    stubApi({
      "GET /api/garmin/connection": conn(NOT_CONNECTED),
      "PUT /api/garmin/key": () => json(status, body),
    });
    render(<GarminConnectionCard onChanged={() => {}} />);
    await screen.findByLabelText("Garmin Personal API key");
    fireEvent.change(keyInput(), { target: { value: FAKE_KEY } });
    fireEvent.click(screen.getByRole("button", { name: "Save key" }));
    const alert = await screen.findByRole("alert");
    if (typeof expected === "string") expect(alert).toHaveTextContent(expected);
    else expect(alert.textContent).toMatch(expected);
    expect(alert.textContent).not.toContain(FAKE_KEY);
  });

  it("network failure on save", async () => {
    stubApi({
      "GET /api/garmin/connection": conn(NOT_CONNECTED),
      "PUT /api/garmin/key": () => {
        throw new TypeError(`fetch failed for ${FAKE_KEY}`);
      },
    });
    render(<GarminConnectionCard onChanged={() => {}} />);
    await screen.findByLabelText("Garmin Personal API key");
    fireEvent.change(keyInput(), { target: { value: FAKE_KEY } });
    fireEvent.click(screen.getByRole("button", { name: "Save key" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Can't reach the server");
    expect(alert.textContent).not.toContain(FAKE_KEY);
  });
});

describe("remove", () => {
  it("needs a confirm step, then DELETEs and refreshes both", async () => {
    let current = CONNECTED;
    const fetchMock = stubApi({
      "GET /api/garmin/connection": () => json(200, current),
      "DELETE /api/garmin/key": () => {
        current = NOT_CONNECTED;
        return new Response(null, { status: 204 });
      },
    });
    const onChanged = vi.fn();
    render(<GarminConnectionCard onChanged={onChanged} />);
    fireEvent.click(await screen.findByRole("button", { name: "Remove key" }));
    expect(fetchMock.mock.calls.some(([, i]) => i?.method === "DELETE")).toBe(false);
    fireEvent.click(screen.getByRole("button", { name: "Confirm remove" }));
    expect(await screen.findByText("Key removed.")).toBeInTheDocument();
    expect(await screen.findByText("Garmin: not connected")).toBeInTheDocument();
    expect(onChanged).toHaveBeenCalledTimes(1);
  });

  it("v4 D12: the remove verb is set apart and last, with its consequence; the confirm puts Cancel first and the verb as an outline button", async () => {
    stubApi({ "GET /api/garmin/connection": conn(CONNECTED) });
    const { container } = render(<GarminConnectionCard onChanged={() => {}} />);
    const verb = await screen.findByRole("button", { name: "Remove key" });
    const group = screen.getByRole("region", { name: "Remove the key" });
    expect(group).toContainElement(verb);
    expect(container.lastElementChild).toBe(group);
    expect(group).toHaveTextContent("After this we fetch nothing until you add a new key.");
    fireEvent.click(verb);
    const buttons = within(screen.getByRole("alertdialog")).getAllByRole("button");
    expect(buttons.map((b) => b.textContent)).toEqual(["Cancel", "Confirm remove"]);
    expect(buttons[1]).not.toHaveClass("ui-btn");
    expect(buttons[1]).toHaveClass("st-outline");
  });

  it("the key form: Cancel left, Save right as the outline capsule (Settings has no ink button: D6, D49)", async () => {
    stubApi({ "GET /api/garmin/connection": conn(CONNECTED) });
    const { container } = render(<GarminConnectionCard onChanged={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Replace key" }));
    const row = container.querySelector(".st-formrow") as HTMLElement;
    expect(within(row).getAllByRole("button").map((b) => b.textContent)).toEqual(["Cancel", "Save key"]);
    expect(within(row).getByRole("button", { name: "Save key" })).toHaveClass("ui-btn2");
    expect(container.querySelectorAll(".ui-btn, .wk-primary")).toHaveLength(0);
  });

  it("cancel leaves the key alone", async () => {
    const fetchMock = stubApi({ "GET /api/garmin/connection": conn(CONNECTED) });
    render(<GarminConnectionCard onChanged={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Remove key" }));
    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    expect(screen.getByRole("button", { name: "Remove key" })).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("409 on remove shows the environment message", async () => {
    stubApi({
      "GET /api/garmin/connection": conn(CONNECTED),
      "DELETE /api/garmin/key": () => json(409, { code: "MANAGED_BY_ENVIRONMENT" }),
    });
    render(<GarminConnectionCard onChanged={() => {}} />);
    fireEvent.click(await screen.findByRole("button", { name: "Remove key" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirm remove" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(/managed by the environment variable/);
  });
});

describe("secret hygiene", () => {
  it("the key never reaches localStorage, sessionStorage or console, on success or failure", async () => {
    for (const status of [200, 422]) {
      stubApi({
        "GET /api/garmin/connection": conn(NOT_CONNECTED),
        "PUT /api/garmin/key": () =>
          status === 200 ? json(200, CONNECTED) : json(422, { code: "KEY_REJECTED" }),
      });
      const { unmount } = render(<GarminConnectionCard onChanged={() => {}} />);
      await screen.findByLabelText("Garmin Personal API key");
      fireEvent.change(keyInput(), { target: { value: FAKE_KEY } });
      fireEvent.click(screen.getByRole("button", { name: "Save key" }));
      await screen.findByText(status === 200 ? "Key saved." : "Garmin rejected this key");
      unmount();
    }
    const stored = JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage });
    expect(stored).not.toContain(FAKE_KEY);
    for (const spy of consoleSpies) {
      expect(JSON.stringify(spy.mock.calls)).not.toContain(FAKE_KEY);
    }
  });
});

describe("no pills; leading words; status line", () => {
  it("shows a plain status line with the expiry and no badge element", async () => {
    await renderCard(CONNECTED);
    expect(screen.getByText("Garmin: connected · expires in 75 days")).toBeInTheDocument();
    expect(document.querySelector('[class*="badge"], [class*="pill"]')).toBeNull();
  });

  it("invalid alert leads with Problem:", async () => {
    await renderCard({ ...CONNECTED, state: "INVALID", rejectedReason: "401 from Garmin" });
    expect(screen.getByRole("alert")).toHaveTextContent(/^Problem: Garmin rejected the key/);
  });

  it("R5d: the status line leaves out the expiry while the Heads up note shows it, and keeps it otherwise", async () => {
    await renderCard({ ...CONNECTED, daysUntilExpiry: 14 });
    expect(screen.getByText("Garmin: connected")).toBeInTheDocument();
    expect(screen.queryByText(/Garmin: connected ·/)).toBeNull();
    expect(screen.getByRole("status")).toHaveTextContent("Heads up: This key expires in 14 days.");
    cleanup();
    await renderCard({ ...CONNECTED, daysUntilExpiry: 15 });
    expect(screen.getByText("Garmin: connected · expires in 15 days")).toBeInTheDocument();
    expect(screen.queryByText(/Heads up/)).toBeNull();
  });

  it("expiry warning leads with Heads up:", async () => {
    await renderCard({ ...CONNECTED, daysUntilExpiry: 14 });
    expect(screen.getByRole("status")).toHaveTextContent(/^Heads up: This key expires in 14 days\./);
  });
});
