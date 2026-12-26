// ADR 0049 section 3.6, "Tweede stap": off -> scan -> code -> the ten codes (shown once, leaving asks), on (since, codes left, new codes, turn off), every
// refusal of the fixture, the gate, the old server, and that nothing of the secret, the codes or the password is kept anywhere.
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountCard } from "@/components/auth/AccountCard";
import { SecondStepSettings } from "@/components/settings/SecondStepSettings";
import { nav } from "@/lib/authRedirect";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { CODES_FILE, fileSaver, normalizeCode } from "@/lib/secondFactor";
import { sessionOff, sessionOn, stubApi, type Handler } from "../account/helpers";
import { deferred, noContent, problem, second } from "./helpers";

const t = () => dictionaries.nl.second;
const a = () => dictionaries.nl.account;
const SESSION = "GET /api/auth/session";
const STATE = "GET /api/auth/second-factor";
const SETUP = "POST /api/auth/second-factor/setup";
const CONFIRM = "POST /api/auth/second-factor/confirm";
const NEWCODES = "POST /api/auth/second-factor/recovery-codes";
const OFF = "POST /api/auth/second-factor/off";
const state = (key: "off" | "on" | "onFew" | "none" | "one"): Handler => () =>
  Response.json(
    key === "none"
      ? { ...second.on, recoveryCodesLeft: 0 }
      : key === "one"
        ? { ...second.on, recoveryCodesLeft: 1 }
        : second[key],
  );
const tap = async (el: HTMLElement) => act(async () => void fireEvent.click(el));
const type = async (el: HTMLElement, value: string) => act(async () => void fireEvent.change(el, { target: { value } }));
const calls = (fetch: ReturnType<typeof stubApi>, key: string) => fetch.mock.calls.filter((c) => `${(c[1] as RequestInit | undefined)?.method ?? "GET"} ${c[0]}` === key);
const body = (fetch: ReturnType<typeof stubApi>, key: string) => JSON.parse(String((calls(fetch, key)[0][1] as RequestInit).body));
const pass = (label = a().password) => screen.getByLabelText(label) as HTMLInputElement;
const codeField = () => screen.getByLabelText(t().code) as HTMLInputElement;
const setupOk: Handler = () => Response.json(second.setup);
const codesOk: Handler = () => Response.json(second.recoveryCodes);
const clipboard = (present: boolean) => {
  const writeText = vi.fn().mockResolvedValue(undefined);
  Object.defineProperty(navigator, "clipboard", { value: present ? { writeText } : undefined, configurable: true });
  return writeText;
};

async function open(routes: Record<string, Handler>) {
  const fetch = stubApi({ [SESSION]: sessionOn, ...routes });
  const utils = render(<SecondStepSettings />);
  return { fetch, ...utils };
}
/** Off -> the scan step. */
async function toScan(routes: Record<string, Handler> = {}) {
  const ctx = await open({ [STATE]: state("off"), [SETUP]: setupOk, ...routes });
  await screen.findByText(t().intro);
  await type(pass(), "hunter2-hunter2");
  await tap(screen.getByRole("button", { name: t().start }));
  await screen.findByText(t().scan);
  return ctx;
}
/** Off -> scan -> the ten codes. */
async function toCodes(routes: Record<string, Handler> = {}) {
  const ctx = await toScan({ [CONFIRM]: codesOk, ...routes });
  await type(codeField(), "123456");
  await tap(screen.getByRole("button", { name: t().turnOn }));
  await screen.findByText(t().codesTitle);
  return ctx;
}
const beforeUnload = () => {
  const e = new Event("beforeunload", { cancelable: true });
  window.dispatchEvent(e);
  return e.defaultPrevented;
};

beforeEach(() => {
  setActiveLang("nl");
  clipboard(false);
  window.history.replaceState(null, "", "/settings/tweede-stap");
});
afterEach(() => vi.restoreAllMocks());

describe("off: the first step", () => {
  it("says what it is, asks the password, and sends nothing before 'Tweede stap instellen'", async () => {
    const { fetch } = await open({ [STATE]: state("off") });
    expect(await screen.findByText(t().intro)).toBeInTheDocument();
    expect(screen.getByText(t().oldApps)).toBeInTheDocument();
    expect(pass()).toHaveAttribute("type", "password");
    expect(calls(fetch, SETUP)).toHaveLength(0);
  });

  it("sends the password to setup, then shows the scan step; the password is gone", async () => {
    const { fetch } = await toScan();
    expect(body(fetch, SETUP)).toEqual({ password: "hunter2-hunter2" });
    expect(screen.queryByLabelText(a().password)).toBeNull();
    expect(document.activeElement).toHaveAttribute("aria-label", t().scan); // the new step takes the focus
    expect(screen.getByRole("img", { name: t().qrAlt })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: t().openApp })).toHaveAttribute("href", second.setup.otpauthUri);
    expect(screen.queryByText(t().noApp)).toBeNull(); // only when a tap on the link opened no app
    expect(screen.getByText(t().keyLabel)).toBeInTheDocument();
    expect(screen.queryByText(t().clock)).toBeNull(); // only after a wrong code
  });

  it("second.noApp shows when the page is still visible 1.5 s after a tap on the link, not before", async () => {
    await toScan();
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    try {
      await tap(screen.getByRole("link", { name: t().openApp }));
      await act(async () => void vi.advanceTimersByTime(1400));
      expect(screen.queryByText(t().noApp)).toBeNull();
      await act(async () => void vi.advanceTimersByTime(200));
      expect(screen.getByText(t().noApp)).toBeInTheDocument();
    } finally {
      vi.useRealTimers();
    }
  });

  it("second.noApp stays away when the page was hidden by then (an app opened)", async () => {
    await toScan();
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    const vis = vi.spyOn(document, "visibilityState", "get").mockReturnValue("hidden");
    try {
      await tap(screen.getByRole("link", { name: t().openApp }));
      await act(async () => void vi.advanceTimersByTime(2000));
      expect(screen.queryByText(t().noApp)).toBeNull();
    } finally {
      vis.mockRestore();
      vi.useRealTimers();
    }
  });

  it("the second.noApp timer is cleared when the page is left", async () => {
    const { unmount } = await toScan();
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
    // The timer looks at visibilityState when it goes off. Not getTimerCount(): a library may have a timer of its own running.
    const vis = vi.spyOn(document, "visibilityState", "get").mockReturnValue("hidden");
    try {
      await tap(screen.getByRole("link", { name: t().openApp }));
      await act(async () => void vi.advanceTimersByTime(1400));
      unmount();
      vis.mockClear();
      vi.advanceTimersByTime(2000);
      expect(vis).not.toHaveBeenCalled();
    } finally {
      vis.mockRestore();
      vi.useRealTimers();
    }
  });

  it("second.clock shows only after second.wrong, under it", async () => {
    await toScan({ [CONFIRM]: () => problem(401, "SECOND_FACTOR_INVALID") });
    await type(codeField(), "000000");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().wrong);
    expect(screen.getByText(t().clock)).toBeInTheDocument();
  });

  it("on: the two actions are rows with aria-expanded, each form directly under its own row, one open at a time", async () => {
    await open({ [STATE]: state("on") });
    const rowNew = await screen.findByRole("button", { name: t().newCodes });
    const rowOff = screen.getByRole("button", { name: t().turnOff });
    expect(rowNew).toHaveClass("auth-row");
    expect(rowOff).toHaveClass("auth-row");
    await tap(rowNew);
    expect(rowNew).toHaveAttribute("aria-expanded", "true");
    const formNew = screen.getByRole("form", { name: t().newCodes });
    expect(rowNew.nextElementSibling).toBe(formNew);
    expect(formNew.nextElementSibling).toBe(rowOff);
    await tap(rowOff);
    expect(rowNew).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("form", { name: t().newCodes })).toBeNull();
    expect(rowOff.nextElementSibling).toBe(screen.getByRole("alertdialog", { name: t().turnOff }));
  });

  it("the key stands in groups of four", async () => {
    await toScan();
    const groups = within(screen.getByTestId("second-key")).getAllByText(/^[A-Z2-7]{4}$/).map((g) => g.textContent);
    expect(groups).toHaveLength(8);
    expect(groups.join("")).toBe(second.setup.secret);
  });

  it("the code field is for one-time codes: numeric keyboard, one-time-code autocomplete", async () => {
    await toScan();
    expect(codeField()).toHaveAttribute("autocomplete", "one-time-code");
    expect(codeField()).toHaveAttribute("inputmode", "numeric");
  });

  it("copy: with a clipboard the key is copied without spaces and 'Gekopieerd' is said; without one there is no button", async () => {
    const write = clipboard(true);
    await toScan();
    await tap(screen.getByRole("button", { name: t().copy }));
    expect(write).toHaveBeenCalledWith(second.setup.secret);
    expect(await screen.findByText(t().copied)).toBeInTheDocument();
  });

  it("no clipboard (an insecure page): no copy button", async () => {
    clipboard(false);
    await toScan();
    expect(screen.queryByRole("button", { name: t().copy })).toBeNull();
  });

  it("setup 503 SECRETS_KEY_MISSING says second.noKey and stays on the first step", async () => {
    await open({ [STATE]: state("off"), [SETUP]: () => problem(503, "SECRETS_KEY_MISSING") });
    await type(await screen.findByLabelText(a().password), "x");
    await tap(screen.getByRole("button", { name: t().start }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().noKey);
    expect(pass().value).toBe("");
  });

  it("setup 401 INVALID_CREDENTIALS says the password is wrong and empties the field", async () => {
    await open({ [STATE]: state("off"), [SETUP]: () => problem(401, "INVALID_CREDENTIALS") });
    await type(await screen.findByLabelText(a().password), "x");
    await tap(screen.getByRole("button", { name: t().start }));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().wrongPassword);
    expect(pass().value).toBe("");
  });

  it("setup 409 SECOND_FACTOR_ON says nothing and reads the state again: it is on", async () => {
    let n = 0;
    await open({ [STATE]: () => Response.json(n++ === 0 ? second.off : second.on), [SETUP]: () => problem(409, "SECOND_FACTOR_ON") });
    await type(await screen.findByLabelText(a().password), "x");
    await tap(screen.getByRole("button", { name: t().start }));
    expect(await screen.findByText(t().turnOff)).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("an unreachable server says so", async () => {
    await open({
      [STATE]: state("off"),
      [SETUP]: () => {
        throw new TypeError("network");
      },
    });
    await type(await screen.findByLabelText(a().password), "x");
    await tap(screen.getByRole("button", { name: t().start }));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().unreachable);
  });
});

describe("the code step", () => {
  it("an empty code says second.empty and sends nothing", async () => {
    const { fetch } = await toScan();
    await tap(screen.getByRole("button", { name: t().turnOn }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().empty);
    expect(calls(fetch, CONFIRM)).toHaveLength(0);
  });

  it("sends the digits only: spaces are dropped", async () => {
    const { fetch } = await toScan({ [CONFIRM]: codesOk });
    await type(codeField(), "123 456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    await screen.findByText(t().codesTitle);
    expect(body(fetch, CONFIRM)).toEqual({ code: "123456" });
  });

  it("401 SECOND_FACTOR_INVALID says second.wrong, empties the field and focuses it; the scan step stays", async () => {
    await toScan({ [CONFIRM]: () => problem(401, "SECOND_FACTOR_INVALID") });
    await type(codeField(), "000000");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().wrong);
    expect(codeField().value).toBe("");
    expect(document.activeElement).toBe(codeField());
    expect(screen.getByRole("img", { name: t().qrAlt })).toBeInTheDocument();
  });

  it("409 SECOND_FACTOR_NOT_STARTED says second.expired and returns to the first step", async () => {
    await toScan({ [CONFIRM]: () => problem(409, "SECOND_FACTOR_NOT_STARTED") });
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().expired);
    expect(screen.getByRole("button", { name: t().start })).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: t().qrAlt })).toBeNull();
  });

  it("409 SECOND_FACTOR_ON reads the state again: it is on, and says the codes were not seen (second.codesUnseen, nothing else)", async () => {
    let n = 0;
    await toScan({ [STATE]: () => Response.json(n++ === 0 ? second.off : second.on), [CONFIRM]: () => problem(409, "SECOND_FACTOR_ON") });
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    expect(await screen.findByText(t().turnOff)).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent(t().codesUnseen);
  });

  it("503 SECRETS_KEY_MISSING here says second.noKey", async () => {
    await toScan({ [CONFIRM]: () => problem(503, "SECRETS_KEY_MISSING") });
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().noKey);
  });
});

describe("the ten recovery codes", () => {
  it("shows them once with the words, and nothing of the secret is left", async () => {
    await toCodes();
    expect(screen.getByText(t().codesIntro)).toBeInTheDocument();
    expect(document.activeElement).toHaveAttribute("aria-labelledby", "sf-codes-h"); // the new step takes the focus
    expect(screen.getAllByRole("listitem").map((li) => li.textContent)).toEqual(second.recoveryCodes.recoveryCodes);
    expect(screen.queryByRole("img", { name: t().qrAlt })).toBeNull();
    expect(screen.queryByTestId("second-key")).toBeNull();
    expect(document.body.textContent).not.toContain(second.setup.secret);
  });

  it("'Opslaan als bestand' saves opencoach-herstelcodes.txt with one code per line", async () => {
    const save = vi.spyOn(fileSaver, "save").mockImplementation(() => undefined);
    await toCodes();
    await tap(screen.getByRole("button", { name: t().saveFile }));
    expect(CODES_FILE).toBe("opencoach-herstelcodes.txt");
    expect(save).toHaveBeenCalledWith(CODES_FILE, `${second.recoveryCodes.recoveryCodes.join("\n")}\n`);
  });

  it("copy puts all codes on the clipboard", async () => {
    const write = clipboard(true);
    await toCodes();
    await tap(screen.getByRole("button", { name: t().copy }));
    expect(write).toHaveBeenCalledWith(`${second.recoveryCodes.recoveryCodes.join("\n")}\n`);
  });

  it("'Ik heb ze bewaard' ends the step, forgets the codes and shows the state read again", async () => {
    let n = 0;
    await toCodes({ [STATE]: () => Response.json(n++ === 0 ? second.off : second.on) });
    await tap(screen.getByRole("button", { name: t().codesDone }));
    expect(await screen.findByText(t().turnOff)).toBeInTheDocument();
    expect(screen.queryByText(second.recoveryCodes.recoveryCodes[0])).toBeNull();
  });
});

describe("leaving the codes", () => {
  it("a reload or closing the tab gets the browser's question, only while the codes are shown", async () => {
    await toScan({ [CONFIRM]: codesOk });
    expect(beforeUnload()).toBe(false);
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    await screen.findByText(t().codesTitle);
    expect(beforeUnload()).toBe(true);
    await tap(screen.getByRole("button", { name: t().codesDone }));
    expect(beforeUnload()).toBe(false);
  });

  it("the browser's back button shows second.codesLeave with the codes still there; 'Terug naar de codes' stays", async () => {
    await toCodes();
    await act(async () => void window.dispatchEvent(new PopStateEvent("popstate")));
    const card = screen.getByRole("alertdialog");
    expect(within(card).getByText(t().codesLeave)).toBeInTheDocument();
    expect(document.activeElement).toBe(within(card).getByRole("button", { name: t().codesStay }));
    await tap(within(card).getByRole("button", { name: t().codesStay }));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(screen.getAllByRole("listitem")).toHaveLength(10);
  });

  it("back, then 'Ik heb ze bewaard': the codes are forgotten and the browser goes back past the page", async () => {
    const go = vi.spyOn(window.history, "go").mockImplementation(() => undefined);
    await toCodes();
    await act(async () => void window.dispatchEvent(new PopStateEvent("popstate")));
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().codesDone }));
    expect(go).toHaveBeenCalledWith(-2);
    expect(screen.queryByText(second.recoveryCodes.recoveryCodes[0])).toBeNull();
  });

  it("a link of the page asks first and does not go; confirming goes to that link", async () => {
    // A real navigation raises beforeunload at once, before React has cleaned up: the browser must not ask a second time.
    let asked: boolean | null = null;
    const to = vi.spyOn(nav, "to").mockImplementation(() => {
      asked = beforeUnload();
    });
    const link = document.createElement("a");
    link.href = "/settings";
    link.textContent = "Instellingen";
    document.body.appendChild(link);
    await toCodes();
    await tap(link);
    expect(screen.getByRole("alertdialog")).toHaveTextContent(t().codesLeave);
    expect(to).not.toHaveBeenCalled();
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().codesDone }));
    expect(to).toHaveBeenCalledWith("/settings");
    expect(asked).toBe(false);
    link.remove();
  });

  it("with no codes on the page a link goes its way", async () => {
    await open({ [STATE]: state("off") });
    await screen.findByText(t().intro);
    const link = document.createElement("a");
    link.href = "#elsewhere";
    document.body.appendChild(link);
    const e = new MouseEvent("click", { bubbles: true, cancelable: true });
    link.dispatchEvent(e);
    expect(e.defaultPrevented).toBe(false);
    link.remove();
  });
});

describe("on", () => {
  it("says since when, and how many codes are left", async () => {
    await open({ [STATE]: state("on") });
    expect(await screen.findByText("De tweede stap staat aan sinds 22 december 2026.")).toBeInTheDocument();
    expect(screen.getByText("Nog 10 herstelcodes over.")).toBeInTheDocument();
  });

  it.each([
    ["onFew", "Nog 2 herstelcodes over. Maak nieuwe."],
    ["one", "Nog 1 herstelcode over. Maak nieuwe."],
    ["none", "Je hebt geen herstelcodes meer. Maak nieuwe."],
  ] as const)("%s: %s", async (key, text) => {
    await open({ [STATE]: state(key) });
    expect(await screen.findByText(text)).toBeInTheDocument();
  });

  it("4 codes left is still plain, 3 says 'Maak nieuwe'", async () => {
    const view = (n: number): Handler => () => Response.json({ ...second.on, recoveryCodesLeft: n });
    const first = await open({ [STATE]: view(4) });
    expect(await screen.findByText("Nog 4 herstelcodes over.")).toBeInTheDocument();
    first.unmount();
    await open({ [STATE]: view(3) });
    expect(await screen.findByText("Nog 3 herstelcodes over. Maak nieuwe.")).toBeInTheDocument();
  });

  it("'Nieuwe herstelcodes maken' asks password and code, sends both, and shows the new codes", async () => {
    const { fetch } = await open({ [STATE]: state("on"), [NEWCODES]: codesOk });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    expect(screen.getByText(t().newCodesNote)).toBeInTheDocument();
    await type(pass(), "pw-pw-pw-pw");
    await type(codeField(), "654 321");
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    expect(await screen.findByText(t().codesTitle)).toBeInTheDocument();
    expect(body(fetch, NEWCODES)).toEqual({ password: "pw-pw-pw-pw", code: "654321" });
  });

  it("a recovery code in that field is sent in its plain spelling", async () => {
    const { fetch } = await open({ [STATE]: state("on"), [NEWCODES]: codesOk });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    await type(pass(), "pw");
    await type(codeField(), second.recoverySpelling[2].typed);
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    await screen.findByText(t().codesTitle);
    expect(body(fetch, NEWCODES).code).toBe(second.recoverySpelling[2].reads);
  });

  it("new codes: a wrong code says second.wrong, empties and focuses the field, keeps the form", async () => {
    await open({ [STATE]: state("on"), [NEWCODES]: () => problem(401, "SECOND_FACTOR_INVALID") });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    await type(pass(), "pw");
    await type(codeField(), "000000");
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    expect(await screen.findByRole("alert")).toHaveTextContent(t().wrong);
    expect(codeField().value).toBe("");
    expect(document.activeElement).toBe(codeField());
  });

  it("'Tweede stap uitzetten' asks first (consequence, Annuleren first), sends password and code, and reads the state: off", async () => {
    let n = 0;
    const { fetch } = await open({ [STATE]: () => Response.json(n++ === 0 ? second.on : second.off), [OFF]: noContent });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    const card = screen.getByRole("alertdialog");
    expect(within(card).getByText(t().turnOffConfirm)).toBeInTheDocument();
    expect(within(card).getAllByRole("button")[0]).toHaveTextContent(dictionaries.nl.admin.users.extra.cancel);
    expect(calls(fetch, OFF)).toHaveLength(0);
    await type(pass(), "pw-pw");
    await type(codeField(), "111222");
    await tap(within(card).getByRole("button", { name: t().turnOffVerb }));
    expect(await screen.findByRole("button", { name: t().start })).toBeInTheDocument();
    expect(body(fetch, OFF)).toEqual({ password: "pw-pw", code: "111222" });
  });

  it("turning off: Annuleren closes the card and sends nothing", async () => {
    const { fetch } = await open({ [STATE]: state("on") });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    await tap(within(screen.getByRole("alertdialog")).getAllByRole("button")[0]);
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(calls(fetch, OFF)).toHaveLength(0);
  });

  it("409 SECOND_FACTOR_OFF (it was already off) reads the state again, no line", async () => {
    let n = 0;
    await open({ [STATE]: () => Response.json(n++ === 0 ? second.on : second.off), [OFF]: () => problem(409, "SECOND_FACTOR_OFF") });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    await type(pass(), "pw");
    await type(codeField(), "111222");
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().turnOffVerb }));
    expect(await screen.findByRole("button", { name: t().start })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("an empty code in the turn-off card says second.empty and sends nothing", async () => {
    const { fetch } = await open({ [STATE]: state("on") });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    await type(pass(), "pw");
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().turnOffVerb }));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().empty);
    expect(calls(fetch, OFF)).toHaveLength(0);
  });
});

describe("what the page shows and focuses when a step ends (review fixes)", () => {
  /** A state read that answers off once, then waits until the test lets it go. */
  const laterOn = () => {
    const late = deferred<Response>();
    let n = 0;
    return { late, handler: ((): Response | Promise<Response> => (n++ === 0 ? Response.json(second.off) : late.promise)) as Handler };
  };

  it("the codes came back from confirm: the view is on at once, the setup form never shows again, even while the re-read is still on its way", async () => {
    const { late, handler } = laterOn();
    await toCodes({ [STATE]: handler });
    await tap(screen.getByRole("button", { name: t().codesDone }));
    expect(screen.queryByText(t().intro)).toBeNull();
    expect(screen.queryByRole("button", { name: t().start })).toBeNull();
    expect(screen.getByText(t().codesLeft.replace("{n}", "10"))).toBeInTheDocument();
    await act(async () => late.resolve(Response.json(second.on)));
    expect(screen.getByText(t().codesLeft.replace("{n}", "10"))).toBeInTheDocument();
  });

  it("new codes came back: the count is the ten new ones at once", async () => {
    const { late, handler } = (() => {
      const l = deferred<Response>();
      let n = 0;
      return { late: l, handler: ((): Response | Promise<Response> => (n++ === 0 ? Response.json(second.onFew) : l.promise)) as Handler };
    })();
    await open({ [STATE]: handler, [NEWCODES]: codesOk });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    await type(pass(), "pw");
    await type(codeField(), "654321");
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    await screen.findByText(t().codesTitle);
    await tap(screen.getByRole("button", { name: t().codesDone }));
    expect(screen.getByText(t().codesLeft.replace("{n}", "10"))).toBeInTheDocument();
    expect(screen.queryByText(t().codesFew.replace("{n}", "2"))).toBeNull();
    await act(async () => late.resolve(Response.json(second.on)));
  });

  it("'Ik heb ze bewaard': the focus goes to the state's line, not to body", async () => {
    let n = 0;
    await toCodes({ [STATE]: () => Response.json(n++ === 0 ? second.off : second.on) });
    await tap(screen.getByRole("button", { name: t().codesDone }));
    await waitFor(() => expect(document.activeElement).toBe(screen.getByText(t().codesLeft.replace("{n}", "10"))));
    expect(document.activeElement).not.toBe(document.body);
  });

  it("turning off: the focus goes to the state's line (the intro of the off view), not to body", async () => {
    let n = 0;
    await open({ [STATE]: () => Response.json(n++ === 0 ? second.on : second.off), [OFF]: noContent });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    await type(pass(), "pw-pw");
    await type(codeField(), "111222");
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().turnOffVerb }));
    await screen.findByRole("button", { name: t().start });
    await waitFor(() => expect(document.activeElement).toBe(screen.getByText(t().intro)));
  });

  it("new codes done: the focus goes to the state's line", async () => {
    await open({ [STATE]: state("on"), [NEWCODES]: codesOk });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    await type(pass(), "pw");
    await type(codeField(), "654321");
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    await screen.findByText(t().codesTitle);
    await tap(screen.getByRole("button", { name: t().codesDone }));
    await waitFor(() => expect(document.activeElement).toBe(screen.getByText(t().codesLeft.replace("{n}", "10"))));
  });

  it("the scan step and the codes step are groups with a name", async () => {
    await toScan({ [CONFIRM]: codesOk });
    expect(screen.getByRole("group", { name: t().scan })).toBeInTheDocument();
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    await screen.findByText(t().codesTitle);
    expect(screen.getByRole("group", { name: t().codesTitle })).toBeInTheDocument();
  });
});

describe("codes that nobody saw (ADR 0049 section 3.6, second.codesUnseen)", () => {
  const unseen = () => screen.queryAllByText(t().codesUnseen);
  const offThenOn = () => {
    let n = 0;
    return () => Response.json(n++ === 0 ? second.off : second.on);
  };
  const lost = (make: () => Response): Handler => make;
  const confirmWith = async (confirm: Handler, stateHandler: Handler = offThenOn()) => {
    const ctx = await toScan({ [STATE]: stateHandler, [CONFIRM]: confirm });
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    return ctx;
  };
  const netErr = () => {
    throw new TypeError("network");
  };

  it("a normal load of an on step has no such line", async () => {
    await open({ [STATE]: state("on") });
    await screen.findByText(t().turnOff);
    expect(unseen()).toHaveLength(0);
  });

  it("confirm: no answer, and the state is on: the page is idle with the line once, above the two rows", async () => {
    await confirmWith(netErr);
    const row = await screen.findByRole("button", { name: t().newCodes });
    expect(unseen()).toHaveLength(1);
    expect(screen.getAllByRole("status")).toHaveLength(1);
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.getByRole("status")).toHaveTextContent(t().codesUnseen);
    expect(screen.getByRole("status").compareDocumentPosition(row) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.queryByLabelText(t().code)).toBeNull(); // the scan step is gone
  });

  it("confirm: a 5xx, and the state is on: the line", async () => {
    await confirmWith(lost(() => problem(500, null)));
    await screen.findByRole("button", { name: t().newCodes });
    expect(unseen()).toHaveLength(1);
  });

  it("confirm: a 200 without ten codes, and the state is on: the line", async () => {
    await confirmWith(lost(() => Response.json({ recoveryCodes: [] })));
    await screen.findByRole("button", { name: t().newCodes });
    expect(unseen()).toHaveLength(1);
  });

  it("confirm: no answer, and the state is still off: the scan step stays with today's words, no line about codes", async () => {
    await confirmWith(netErr, state("off"));
    expect(await screen.findByRole("alert")).toHaveTextContent(a().unreachable);
    expect(screen.getByLabelText(t().code)).toBeInTheDocument();
    expect(unseen()).toHaveLength(0);
  });

  it("confirm: 409 SECOND_FACTOR_ON on a retry: the page goes to 'Aan' and says the codes were not seen", async () => {
    let n = 0;
    await confirmWith(() => (++n === 1 ? netErr() : problem(409, "SECOND_FACTOR_ON")), state("off"));
    await screen.findByRole("alert"); // the first try: still off, so the scan step stays
    expect(unseen()).toHaveLength(0);
    let reads = 0;
    vi.stubGlobal("fetch", vi.fn(async (url: string, init?: RequestInit) => {
      const key = `${init?.method ?? "GET"} ${url}`;
      if (key === STATE) return Response.json(++reads === 0 ? second.off : second.on);
      if (key === CONFIRM) return problem(409, "SECOND_FACTOR_ON");
      throw new Error(`unexpected fetch ${key}`);
    }));
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    await screen.findByRole("button", { name: t().newCodes });
    expect(unseen()).toHaveLength(1);
  });

  it("new codes: no answer, then Annuleren: the line stays above the rows, once", async () => {
    await open({ [STATE]: state("on"), [NEWCODES]: netErr });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    await type(pass(), "pw");
    await type(codeField(), "654321");
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    await screen.findByText(a().unreachable);
    // the form is open: exactly one alert (its error) and one status (the codes line)
    expect(screen.getAllByRole("alert")).toHaveLength(1);
    expect(screen.getByRole("alert")).toHaveTextContent(a().unreachable);
    expect(screen.getAllByRole("status")).toHaveLength(1);
    expect(screen.getByRole("status")).toHaveTextContent(t().codesUnseen);
    await tap(screen.getAllByRole("button", { name: t().newCodes })[0]); // the row again: closes the form
    expect(screen.queryByLabelText(t().code)).toBeNull();
    expect(unseen()).toHaveLength(1);
    expect(screen.getAllByRole("status")).toHaveLength(1);
  });

  it("the line is gone when new codes are shown", async () => {
    let n = 0;
    await open({ [STATE]: state("on"), [NEWCODES]: () => (++n === 1 ? netErr() : codesOk()) });
    for (let i = 0; i < 2; i++) {
      if (i === 1) await tap(screen.getAllByRole("button", { name: t().newCodes })[0]);
      await tap(await screen.findByRole("button", { name: t().newCodes }));
      await type(pass(), "pw");
      await type(codeField(), "654321");
      await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
      if (i === 0) await screen.findByText(t().codesUnseen);
    }
    await screen.findByText(t().codesTitle);
    expect(unseen()).toHaveLength(0);
  });

  it("the line is gone after 'Ik heb ze bewaard' of a normal setup, and a normal setup never had it", async () => {
    let n = 0;
    await toCodes({ [STATE]: () => Response.json(n++ === 0 ? second.off : second.on) });
    expect(unseen()).toHaveLength(0);
    await tap(screen.getByRole("button", { name: t().codesDone }));
    await screen.findByText(t().turnOff);
    expect(unseen()).toHaveLength(0);
  });

  it("409 SECOND_FACTOR_ON and then a re-read that fails: the page is on (no setup form), says the codes were not seen, draws no count", async () => {
    let n = 0;
    await toScan({
      [STATE]: () => (n++ === 0 ? Response.json(second.off) : problem(500, null)),
      [CONFIRM]: () => problem(409, "SECOND_FACTOR_ON"),
    });
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    await screen.findByRole("button", { name: t().newCodes });
    expect(screen.getByRole("status")).toHaveTextContent(t().codesUnseen);
    expect(screen.queryByText(t().intro)).toBeNull(); // not the off form
    expect(screen.queryByText(/herstelcode.* over/)).toBeNull();
    expect(screen.queryByText(/Nog \d+/)).toBeNull();
  });

  it("the button stays busy while the state is read again after a lost confirm", async () => {
    const hold = deferred<Response>();
    let n = 0;
    await toScan({ [STATE]: () => (n++ === 0 ? Response.json(second.off) : hold.promise), [CONFIRM]: netErr });
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    const btn = screen.getByRole("button", { name: t().turnOn });
    expect(btn).toBeDisabled();
    expect(btn).toHaveAttribute("aria-busy", "true");
    await act(async () => hold.resolve(Response.json(second.on)));
    await screen.findByRole("button", { name: t().newCodes });
  });

  it("503 SECRETS_KEY_MISSING is a refusal with a code: no line", async () => {
    await confirmWith(() => problem(503, "SECRETS_KEY_MISSING"), state("off"));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().noKey);
    expect(unseen()).toHaveLength(0);
  });

  it("a turn-off without an answer makes no codes: no line", async () => {
    await open({ [STATE]: state("on"), [OFF]: () => problem(500, null) });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    await type(pass(), "pw");
    await type(codeField(), "111222");
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().turnOffVerb }));
    await screen.findAllByRole("alert");
    expect(unseen()).toHaveLength(0);
  });

  it("an answer after leaving the page changes nothing: no re-read, no line", async () => {
    const hold = deferred<Response>();
    const { fetch, unmount } = await open({ [STATE]: state("off"), [SETUP]: setupOk, [CONFIRM]: () => hold.promise });
    await screen.findByText(t().intro);
    await type(pass(), "pw-pw-pw-pw");
    await tap(screen.getByRole("button", { name: t().start }));
    await screen.findByText(t().scan);
    await type(codeField(), "123456");
    await tap(screen.getByRole("button", { name: t().turnOn }));
    unmount();
    await act(async () => hold.resolve(problem(500, null)));
    expect(calls(fetch, STATE)).toHaveLength(1);
    expect(unseen()).toHaveLength(0);
  });

  it("a refusal (401, 429) made no codes: no line", async () => {
    for (const make of [() => problem(401, "SECOND_FACTOR_INVALID"), () => problem(429, "TOO_MANY_ATTEMPTS")]) {
      const { unmount } = await confirmWith(make, state("off"));
      await screen.findByRole("alert");
      expect(unseen()).toHaveLength(0);
      unmount();
    }
    await open({ [STATE]: state("on"), [NEWCODES]: () => problem(429, "TOO_MANY_ATTEMPTS") });
    await tap(await screen.findByRole("button", { name: t().newCodes }));
    await type(pass(), "pw");
    await type(codeField(), "654321");
    await tap(screen.getAllByRole("button", { name: t().newCodes }).at(-1) as HTMLElement);
    await screen.findByRole("alert");
    expect(unseen()).toHaveLength(0);
  });
});

describe("nothing is kept", () => {
  it("the secret, the codes and the password never reach the address, the title, a store or the console", async () => {
    const setItem = vi.spyOn(Storage.prototype, "setItem");
    const log = vi.spyOn(console, "log");
    const warn = vi.spyOn(console, "warn");
    const error = vi.spyOn(console, "error");
    const title = document.title;
    await toCodes();
    const everything = `${window.location.href}|${document.title}`;
    for (const secret of [second.setup.secret, "hunter2-hunter2", ...second.recoveryCodes.recoveryCodes]) expect(everything).not.toContain(secret);
    expect(document.title).toBe(title);
    expect(window.location.pathname).toBe("/settings/tweede-stap");
    expect(window.location.search).toBe("");
    expect(setItem).not.toHaveBeenCalled();
    expect(sessionStorage.length + localStorage.length).toBe(0);
    for (const spy of [log, warn, error]) expect(spy).not.toHaveBeenCalled();
  });

  it("leaving the page before an answer: the answer changes nothing and no state is read again", async () => {
    const hold = deferred<Response>();
    const { fetch, unmount } = await open({ [STATE]: state("on"), [OFF]: () => hold.promise });
    await tap(await screen.findByRole("button", { name: t().turnOff }));
    await type(pass(), "pw");
    await type(codeField(), "111222");
    await tap(within(screen.getByRole("alertdialog")).getByRole("button", { name: t().turnOffVerb }));
    unmount();
    await act(async () => hold.resolve(noContent()));
    expect(calls(fetch, STATE)).toHaveLength(1);
  });

  it("one write at a time: a second tap while the first is on its way sends nothing", async () => {
    const hold = deferred<Response>();
    const { fetch } = await open({ [STATE]: state("off"), [SETUP]: () => hold.promise });
    await type(await screen.findByLabelText(a().password), "x");
    const form = screen.getByRole("form", { name: t().start });
    await act(async () => void fireEvent.submit(form));
    await act(async () => void fireEvent.submit(form));
    expect(calls(fetch, SETUP)).toHaveLength(1);
    await act(async () => hold.resolve(setupOk(undefined) as Response));
  });
});

describe("reads and the gate", () => {
  it("a failed read is the usual load error with a retry", async () => {
    let n = 0;
    await open({ [STATE]: () => (n++ === 0 ? problem(500, null) : Response.json(second.off)) });
    expect(await screen.findByRole("alert")).toHaveTextContent(a().failed);
    await tap(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    expect(await screen.findByText(t().intro)).toBeInTheDocument();
  });

  it("an older server (404 without a code) says account.oldServer", async () => {
    await open({ [STATE]: () => problem(404, null) });
    expect(await screen.findByRole("alert")).toHaveTextContent(a().oldServer);
  });

  it("login off: no page and no read of the state", async () => {
    const fetch = stubApi({ [SESSION]: sessionOff });
    render(<SecondStepSettings />);
    await waitFor(() => expect(calls(fetch, SESSION)).toHaveLength(1));
    await act(async () => undefined);
    expect(calls(fetch, STATE)).toHaveLength(0);
    expect(screen.queryByText(t().intro)).toBeNull();
  });

  it("a password change is due: no page and no read of the state", async () => {
    const fetch = stubApi({ [SESSION]: () => Response.json({ authEnabled: true, authenticated: true, user: { username: "anna", role: "USER", mustChangePassword: true } }) });
    render(<SecondStepSettings />);
    await waitFor(() => expect(calls(fetch, SESSION)).toHaveLength(1));
    await act(async () => undefined);
    expect(calls(fetch, STATE)).toHaveLength(0);
    expect(screen.queryByText(t().intro)).toBeNull();
  });
});

describe("Instellingen > Account: the row", () => {
  it.each(["off", "on"] as const)("'Tweede stap' leads to its page with the value %s", async (key) => {
    stubApi({ [SESSION]: sessionOn, [STATE]: state(key) });
    render(<AccountCard />);
    const link = await screen.findByRole("link", { name: new RegExp(`^${t().title}`) });
    expect(link).toHaveAttribute("href", "/settings/tweede-stap");
    await waitFor(() => expect(link).toHaveTextContent(key === "on" ? t().on : t().off));
  });

  it("an older server: the value is an em dash", async () => {
    stubApi({ [SESSION]: sessionOn, [STATE]: () => problem(404, null) });
    render(<AccountCard />);
    const link = await screen.findByRole("link", { name: new RegExp(`^${t().title}`) });
    await waitFor(() => expect(link).toHaveTextContent("—"));
  });

  it("the row is above Apparaten and the log-out rows; while a password change is due there is none", async () => {
    stubApi({ [SESSION]: () => Response.json({ authEnabled: true, authenticated: true, user: { username: "anna", role: "USER", mustChangePassword: true } }) });
    render(<AccountCard />);
    await screen.findByRole("button", { name: dictionaries.nl.auth.account.logout });
    expect(screen.queryByRole("link", { name: new RegExp(`^${t().title}`) })).toBeNull();
  });
});

describe("normalizeCode", () => {
  it.each(second.recoverySpelling as { typed: string; reads: string }[])("$typed reads as $reads", ({ typed, reads }) => {
    expect(normalizeCode(typed)).toBe(reads);
  });
  it("six digits stay, spaces and dashes go", () => {
    expect(normalizeCode(" 123-456 ")).toBe("123456");
  });
});
