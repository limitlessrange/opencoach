// ADR 0049 section 1.4, "Je gegevens downloaden": every row of the state table, every refusal of the fixture, the plain-link download.
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ExportSettings } from "@/components/settings/ExportSettings";
import { download, exportUrl } from "@/lib/account";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { fixture, refusal, sessionOff, sessionOn, stubApi, type Handler } from "./helpers";

const t = () => dictionaries.nl.account;
let start: ReturnType<typeof vi.spyOn>;
beforeEach(() => {
  setActiveLang("nl");
  start = vi.spyOn(download, "start").mockImplementation(() => {});
});
afterEach(() => vi.restoreAllMocks());

const password = () => screen.getByLabelText(t().password) as HTMLInputElement;
const submitButton = () => screen.getByRole("button", { name: t().export.submit });
async function open(routes: Record<string, Handler> = {}) {
  const fetch = stubApi({ "GET /api/auth/session": sessionOn, ...routes });
  render(<ExportSettings />);
  await screen.findByLabelText(t().password);
  return fetch;
}
const type = (pw = fixture.exportRequest.password) => fireEvent.change(password(), { target: { value: pw } });
const posts = (fetch: ReturnType<typeof stubApi>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST");

describe("Je gegevens downloaden", () => {
  it("idle: the two sentences, the password field and the verb", async () => {
    await open();
    expect(screen.getByText(t().export.intro)).toBeInTheDocument();
    expect(screen.getByText(t().export.note)).toBeInTheDocument();
    expect(password()).toHaveAttribute("type", "password");
    expect(submitButton()).toBeEnabled();
  });

  it("login off: nothing is drawn, and nothing but the session is asked", async () => {
    const fetch = stubApi({ "GET /api/auth/session": sessionOff });
    const { container } = render(<ExportSettings />);
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));
    expect(container.querySelector("form")).toBeNull();
  });

  it("sends the password and the language, then goes to the ticket with a plain link: the zip is never fetched; the line says it started", async () => {
    const fetch = await open({ "POST /api/account/export": () => Response.json(fixture.exportTicket) });
    type();
    await act(async () => fireEvent.click(submitButton()));
    const [url, init] = posts(fetch)[0] as [string, RequestInit];
    expect(url).toBe("/api/account/export");
    expect(JSON.parse(String(init.body))).toEqual({ password: fixture.exportRequest.password, lang: "nl" });
    expect(start).toHaveBeenCalledTimes(1);
    expect(start).toHaveBeenCalledWith(`/api/account/export/${fixture.exportTicket.ticket}`);
    expect(start.mock.calls[0][0]).toBe(exportUrl(fixture.exportTicket.ticket));
    expect(fetch.mock.calls.map((c) => c[0] as string).filter((u) => u.includes("/export/"))).toEqual([]); // never a fetch of the file
    expect(screen.getByRole("status")).toHaveTextContent(t().export.started);
    expect(password()).toHaveValue(""); // cleared after the attempt
  });

  it("English asks for an English README", async () => {
    setActiveLang("en");
    const fetch = stubApi({ "GET /api/auth/session": sessionOn, "POST /api/account/export": () => Response.json(fixture.exportTicket) });
    render(<ExportSettings />);
    const field = await screen.findByLabelText(dictionaries.en.account.password);
    fireEvent.change(field, { target: { value: "a-long-password" } });
    await act(async () => fireEvent.click(screen.getByRole("button", { name: dictionaries.en.account.export.submit })));
    expect(JSON.parse(String((posts(fetch)[0][1] as RequestInit).body)).lang).toBe("en");
  });

  it("running: the button is busy and off; a second tap in the same frame sends one request", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = await open({ "POST /api/account/export": () => new Promise<Response>((res) => (release = res)) });
    type();
    await act(async () => {
      fireEvent.submit(submitButton().closest("form")!);
      fireEvent.submit(submitButton().closest("form")!);
    });
    expect(submitButton()).toBeDisabled();
    expect(submitButton()).toHaveAttribute("aria-busy", "true");
    expect(posts(fetch)).toHaveLength(1);
    await act(async () => release(Response.json(fixture.exportTicket)));
    expect(submitButton()).toBeEnabled();
    expect(start).toHaveBeenCalledTimes(1);
  });

  it("an empty password sends nothing", async () => {
    const fetch = await open();
    await act(async () => fireEvent.submit(submitButton().closest("form")!));
    expect(posts(fetch)).toHaveLength(0);
  });

  describe.each(fixture.refusals.filter((r) => r.code !== "EXPORT_TICKET_GONE" && r.code !== "OWNER_PROTECTED" && r.code !== "LAST_ADMIN"))(
    "fails with $status $code",
    (r) => {
      it("says its sentence under the button, starts no download, clears the password, and the next tap starts again", async () => {
        let first = true;
        const fetch = await open({
          "POST /api/account/export": () => {
            if (first) {
              first = false;
              return refusal(r);
            }
            return Response.json(fixture.exportTicket);
          },
        });
        type("wrong-one");
        await act(async () => fireEvent.click(submitButton()));
        const line = await screen.findByRole("alert");
        expect(line.textContent).not.toBe("");
        expect(start).not.toHaveBeenCalled();
        expect(password()).toHaveValue("");
        expect(submitButton()).toBeEnabled();
        type();
        await act(async () => fireEvent.click(submitButton()));
        expect(posts(fetch)).toHaveLength(2);
        expect(start).toHaveBeenCalledTimes(1);
        expect(screen.queryByRole("alert")).toBeNull();
      });
    },
  );

  it.each([
    [401, "INVALID_CREDENTIALS", null, "Het wachtwoord klopt niet."],
    [429, "TOO_MANY_ATTEMPTS", 540, "Te veel pogingen. Probeer het over 9 minuten opnieuw."],
    [429, "EXPORT_LIMIT", 43200, "Je kunt vijf keer per 24 uur downloaden. Probeer het later opnieuw."],
    [409, "EXPORT_BUSY", null, "Er loopt al een download. Wacht tot die klaar is."],
    [403, "DEMO_READ_ONLY", null, "Niet beschikbaar in de demo."],
    [404, null, null, "Je server kent dit nog niet. Werk hem eerst bij."],
    [500, null, null, "Er ging iets mis. Probeer het zo nog eens."],
  ])("%i %s reads as its sentence", async (status, code, retryAfter, text) => {
    await open({ "POST /api/account/export": () => refusal({ status, code, retryAfter, word: "" }) });
    type();
    await act(async () => fireEvent.click(submitButton()));
    expect(await screen.findByRole("alert")).toHaveTextContent(text);
  });

  it("no network: the unreachable line, nothing started", async () => {
    await open({
      "POST /api/account/export": () => {
        throw new TypeError("network");
      },
    });
    type();
    await act(async () => fireEvent.click(submitButton()));
    expect(await screen.findByRole("alert")).toHaveTextContent(t().unreachable);
    expect(start).not.toHaveBeenCalled();
  });

  it("a ticket answer without a ticket is a failure, not a download of nothing", async () => {
    await open({ "POST /api/account/export": () => Response.json({}) });
    type();
    await act(async () => fireEvent.click(submitButton()));
    await screen.findByRole("alert");
    expect(start).not.toHaveBeenCalled();
  });

  it("a 401 UNAUTHENTICATED (the session ended) leaves for the login page", async () => {
    const { nav } = await import("@/lib/authRedirect");
    const to = vi.spyOn(nav, "to").mockImplementation(() => {});
    await open({ "POST /api/account/export": () => refusal({ status: 401, code: "UNAUTHENTICATED", retryAfter: null, word: "" }) });
    type();
    await act(async () => fireEvent.click(submitButton()));
    await waitFor(() => expect(to).toHaveBeenCalled());
    expect(String(to.mock.calls[0][0])).toContain("/login");
  });
});

describe("the link click itself", () => {
  it("is a click on a plain link to the ticket's address, never a request from this code", () => {
    vi.restoreAllMocks();
    const clicked: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
      clicked.push(this.getAttribute("href") ?? "");
    });
    const fetch = vi.fn();
    vi.stubGlobal("fetch", fetch);
    download.start(exportUrl("a/b c"));
    expect(clicked).toEqual(["/api/account/export/a%2Fb%20c"]);
    expect(fetch).not.toHaveBeenCalled();
    expect(document.querySelector("a[href^='/api/account/export']")).toBeNull(); // the link does not stay in the page
  });
});
