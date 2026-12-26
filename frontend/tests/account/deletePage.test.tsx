// ADR 0049 section 1.4, "Account verwijderen": the read of GET /api/account, the confirmation, every row of the delete table, every refusal.
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearDraft, draftFor, updateDraft } from "@/components/food/addDraft";
import { DELETED_URL, DeleteAccount } from "@/components/settings/DeleteAccount";
import * as auth from "@/lib/auth";
import * as checkinSaver from "@/lib/checkinSaver";
import * as display from "@/lib/display";
import * as functions from "@/lib/functions";
import * as lastStatus from "@/lib/lastStatus";
import * as syncFailure from "@/lib/syncFailure";
import { nav } from "@/lib/authRedirect";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { fixture, refusal, sessionOff, sessionOn, stubApi, type Handler } from "./helpers";

const t = () => dictionaries.nl.account;
let to: ReturnType<typeof vi.spyOn>;
beforeEach(() => {
  setActiveLang("nl");
  to = vi.spyOn(nav, "to").mockImplementation(() => {});
  clearDraft();
});
afterEach(() => {
  clearDraft();
  vi.restoreAllMocks();
});

const account = (state: string): Handler => () => Response.json({ delete: state });
const password = () => screen.getByLabelText(t().password) as HTMLInputElement;
const submitButton = () => screen.getByRole("button", { name: t().delete.submit });
const verb = () => screen.getByRole("button", { name: t().delete.confirmVerb });
const cancelButton = () => screen.getByRole("button", { name: "Annuleren" });
const type = (pw = fixture.deleteRequest.password) => fireEvent.change(password(), { target: { value: pw } });
const posts = (fetch: ReturnType<typeof stubApi>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST");

async function open(routes: Record<string, Handler> = {}, state = "ALLOWED") {
  const fetch = stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account": account(state), ...routes });
  render(<DeleteAccount />);
  await waitFor(() => expect(document.querySelector("[data-state=ready], [data-state=refused], [data-state=error]")).not.toBeNull());
  return fetch;
}
/** Password typed, "Account verwijderen" tapped: the card is open. */
async function asked(routes: Record<string, Handler> = {}) {
  const fetch = await open(routes);
  type();
  await act(async () => fireEvent.click(submitButton()));
  expect(screen.getByRole("alertdialog")).toBeInTheDocument();
  return fetch;
}

describe("Account verwijderen: what the page reads", () => {
  it("login off: nothing is drawn and GET /api/account is not asked", async () => {
    const fetch = stubApi({ "GET /api/auth/session": sessionOff });
    const { container } = render(<DeleteAccount />);
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));
    expect(container.querySelector("form, [data-state]")).toBeNull();
  });

  it("loading: a skeleton, no form yet", async () => {
    stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account": () => new Promise<Response>(() => undefined) });
    render(<DeleteAccount />);
    await waitFor(() => expect(document.querySelector("[data-state=loading]")).not.toBeNull());
    expect(screen.queryByLabelText(t().password)).toBeNull();
  });

  it("ALLOWED: the intro, the backups line, the feedback line, a link to the download, the password and the verb", async () => {
    await open();
    expect(screen.getByText(t().delete.intro)).toBeInTheDocument();
    expect(screen.getByText(t().delete.backups)).toBeInTheDocument();
    expect(screen.getByText(t().delete.feedback)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: t().delete.downloadFirst })).toHaveAttribute("href", "/settings/downloaden");
    expect(password()).toHaveAttribute("type", "password");
    expect(submitButton()).toBeEnabled();
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it.each([
    ["OWNER", () => t().delete.owner],
    ["LAST_ADMIN", () => t().delete.lastAdmin],
  ])("%s: only that sentence, nothing to tap", async (state, sentence) => {
    await open({}, state);
    expect(screen.getByText(sentence())).toBeInTheDocument();
    expect(screen.queryByLabelText(t().password)).toBeNull();
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.queryByRole("link")).toBeNull();
    expect(screen.queryByText(t().delete.intro)).toBeNull();
  });

  it("the fixture's three states are the three this page knows", async () => {
    expect(Object.values(fixture.account).map((a) => a.delete)).toEqual(["ALLOWED", "OWNER", "LAST_ADMIN"]);
  });

  it("a failed read: its sentence and a retry that reads again", async () => {
    let calls = 0;
    await open({
      "GET /api/account": () => (calls++ === 0 ? refusal({ status: 500, code: null, retryAfter: null, word: "" }) : Response.json({ delete: "ALLOWED" })),
    });
    expect(await screen.findByRole("alert")).toHaveTextContent(t().failed);
    fireEvent.click(screen.getByRole("button", { name: dictionaries.nl.home.retry }));
    await screen.findByLabelText(t().password);
    expect(calls).toBe(2);
  });

  it("an older server (404 without a code) says so on the page", async () => {
    await open({ "GET /api/account": () => refusal({ status: 404, code: null, retryAfter: null, word: "" }) });
    expect(await screen.findByRole("alert")).toHaveTextContent(t().oldServer);
  });

  it("an unknown answer for the state is a failure, not a delete button", async () => {
    await open({ "GET /api/account": () => Response.json({ delete: "SOMETHING_NEW" }) });
    await screen.findByRole("alert");
    expect(screen.queryByLabelText(t().password)).toBeNull();
  });
});

describe("Account verwijderen: the confirmation (Annuleren first, then the verb)", () => {
  it("tapping the verb asks first: no request, the card says what happens, Annuleren comes before Verwijderen, the focus is on Annuleren", async () => {
    const fetch = await open();
    type();
    await act(async () => fireEvent.click(submitButton()));
    const card = screen.getByRole("alertdialog");
    expect(card).toHaveTextContent(t().delete.confirm);
    const buttons = Array.from(card.querySelectorAll("button")).map((b) => b.textContent);
    expect(buttons).toEqual(["Annuleren", t().delete.confirmVerb]);
    expect(cancelButton()).toHaveFocus();
    expect(posts(fetch)).toHaveLength(0);
  });

  it("an empty password asks nothing", async () => {
    await open();
    await act(async () => fireEvent.submit(submitButton().closest("form")!));
    expect(screen.queryByRole("alertdialog")).toBeNull();
  });

  it("Annuleren closes the card, empties the password, gives the focus back to the verb and sends nothing", async () => {
    const fetch = await asked();
    await act(async () => fireEvent.click(cancelButton()));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(password()).toHaveValue("");
    expect(submitButton()).toHaveFocus();
    expect(posts(fetch)).toHaveLength(0);
    expect(to).not.toHaveBeenCalled();
  });
});

describe("Account verwijderen: the delete", () => {
  it("204: sends only the password, clears everything a logout clears and the food draft, then goes to the login page (once, with the line)", async () => {
    const clear = vi.spyOn(auth, "clearSessionState");
    updateDraft("2026-12-01", { text: "twee boterhammen" });
    expect(draftFor("2026-12-01").text).toBe("twee boterhammen");
    const fetch = await asked({ "POST /api/account/delete": () => new Response(null, { status: 204 }) });
    await act(async () => fireEvent.click(verb()));
    const [url, init] = posts(fetch)[0] as [string, RequestInit];
    expect(url).toBe("/api/account/delete");
    expect(JSON.parse(String(init.body))).toEqual({ password: fixture.deleteRequest.password });
    expect(clear).toHaveBeenCalledTimes(1);
    expect(draftFor("2026-12-01").text).toBe(""); // clearDraft
    expect(to).toHaveBeenCalledWith(DELETED_URL);
    expect(DELETED_URL).toBe("/login?deleted=1");
  });

  it("everything a logout clears is cleared: the five resets of logout() each run once on a delete", async () => {
    const five = [
      vi.spyOn(functions, "resetFunctions"),
      vi.spyOn(display, "resetDisplay"),
      vi.spyOn(checkinSaver, "forgetCheckinQueue"),
      vi.spyOn(syncFailure, "resetSyncFailure"),
      vi.spyOn(lastStatus, "forgetLastStatus"),
    ];
    await asked({ "POST /api/account/delete": () => new Response(null, { status: 204 }) });
    await act(async () => fireEvent.click(verb()));
    for (const spy of five) expect(spy).toHaveBeenCalledTimes(1);
  });

  it("running: both buttons are off, a second tap sends one request", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = await asked({ "POST /api/account/delete": () => new Promise<Response>((res) => (release = res)) });
    await act(async () => {
      fireEvent.click(verb());
      fireEvent.click(verb());
    });
    expect(verb()).toBeDisabled();
    expect(cancelButton()).toBeDisabled();
    expect(posts(fetch)).toHaveLength(1);
    await act(async () => release(new Response(null, { status: 204 })));
    expect(to).toHaveBeenCalledTimes(1);
  });

  it("while it runs Annuleren does nothing even when pressed", async () => {
    let release: (r: Response) => void = () => undefined;
    await asked({ "POST /api/account/delete": () => new Promise<Response>((res) => (release = res)) });
    await act(async () => fireEvent.click(verb()));
    await act(async () => fireEvent.click(cancelButton()));
    expect(screen.getByRole("alertdialog")).toBeInTheDocument();
    await act(async () => release(new Response(null, { status: 204 })));
  });

  it("no answer (network): says it is unreachable, clears nothing (the draft stays), does not leave, and the password is gone", async () => {
    const clear = vi.spyOn(auth, "clearSessionState");
    updateDraft("2026-12-01", { text: "twee boterhammen" });
    await asked({
      "POST /api/account/delete": () => {
        throw new TypeError("network");
      },
    });
    await act(async () => fireEvent.click(verb()));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().unreachable);
    expect(clear).not.toHaveBeenCalled();
    expect(draftFor("2026-12-01").text).toBe("twee boterhammen");
    expect(to).not.toHaveBeenCalled();
    expect(password()).toHaveValue("");
    expect(screen.queryByRole("alertdialog")).toBeNull();
    expect(submitButton()).toBeEnabled(); // the next tap asks again (and finds out whether it happened: 401 leaves for the login page)
  });

  it("the next tap after a lost answer is a 401 UNAUTHENTICATED: the page leaves for the login page", async () => {
    await open({ "POST /api/account/delete": () => refusal({ status: 401, code: "UNAUTHENTICATED", retryAfter: null, word: "" }) });
    type();
    await act(async () => fireEvent.click(submitButton()));
    await act(async () => fireEvent.click(verb()));
    await waitFor(() => expect(to).toHaveBeenCalled());
    expect(String(to.mock.calls[0][0])).toContain("/login?next=");
  });

  describe.each(fixture.refusals.filter((r) => !["EXPORT_LIMIT", "EXPORT_BUSY", "EXPORT_TICKET_GONE"].includes(r.code ?? "")))("fails with $status $code", (r) => {
    it("shows its sentence, clears nothing, empties the password, closes the card and leaves the verb usable", async () => {
      const clear = vi.spyOn(auth, "clearSessionState");
      await asked({ "POST /api/account/delete": () => refusal(r) });
      await act(async () => fireEvent.click(verb()));
      const line = await screen.findByRole("alert");
      expect(line.textContent).not.toBe("");
      expect(clear).not.toHaveBeenCalled();
      expect(to).not.toHaveBeenCalled();
      expect(password()).toHaveValue("");
      expect(screen.queryByRole("alertdialog")).toBeNull();
      expect(submitButton()).toBeEnabled();
    });
  });

  it.each([
    [401, "INVALID_CREDENTIALS", null, "Het wachtwoord klopt niet."],
    [429, "TOO_MANY_ATTEMPTS", 540, "Te veel pogingen. Probeer het over 9 minuten opnieuw."],
    [409, "OWNER_PROTECTED", null, "Jij bent de eigenaar van deze server. Dat account kan niet worden verwijderd."],
    [409, "LAST_ADMIN", null, "Jij bent de enige beheerder. Laat eerst iemand anders beheerder worden."],
    [403, "DEMO_READ_ONLY", null, "Niet beschikbaar in de demo."],
    [404, null, null, "Je server kent dit nog niet. Werk hem eerst bij."],
  ])("%i %s reads as its sentence", async (status, code, retryAfter, text) => {
    await asked({ "POST /api/account/delete": () => refusal({ status, code, retryAfter, word: "" }) });
    await act(async () => fireEvent.click(verb()));
    expect(await screen.findByRole("alert")).toHaveTextContent(text);
  });

  it("after a refusal the person can ask again with a new password and it goes through", async () => {
    let first = true;
    const fetch = await asked({
      "POST /api/account/delete": () => {
        if (first) {
          first = false;
          return refusal(fixture.refusals[0]);
        }
        return new Response(null, { status: 204 });
      },
    });
    await act(async () => fireEvent.click(verb()));
    await screen.findByRole("alert");
    type("another-long-password");
    await act(async () => fireEvent.click(submitButton()));
    await act(async () => fireEvent.click(verb()));
    expect(posts(fetch)).toHaveLength(2);
    expect(JSON.parse(String((posts(fetch)[1][1] as RequestInit).body))).toEqual({ password: "another-long-password" });
    expect(to).toHaveBeenCalledWith(DELETED_URL);
  });
});
