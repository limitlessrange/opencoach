// ADR 0049 section 3.6: "everywhere else a form that gets SECOND_FACTOR_REQUIRED shows the same field under the password; nobody has to know beforehand".
// The three forms that ask the password again: change password, download your data, delete the account.
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AccountCard } from "@/components/auth/AccountCard";
import { DeleteAccount } from "@/components/settings/DeleteAccount";
import { ExportSettings } from "@/components/settings/ExportSettings";
import { download } from "@/lib/account";
import { nav } from "@/lib/authRedirect";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sessionOn, stubApi, type Handler } from "../account/helpers";
import { problem } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/settings", useSearchParams: () => new URLSearchParams("") }));

const s = () => dictionaries.nl.second;
const a = () => dictionaries.nl.account;
const au = () => dictionaries.nl.auth.account;
const tap = async (el: HTMLElement) => act(async () => void fireEvent.click(el));
const type = async (el: HTMLElement, value: string) => act(async () => void fireEvent.change(el, { target: { value } }));
const field = () => screen.queryByLabelText(s().code) as HTMLInputElement | null;

interface Form {
  name: string;
  key: string;
  ok: Handler;
  open: (routes: Record<string, Handler>) => Promise<ReturnType<typeof stubApi>>;
  /** Types the password(s) and taps the button that sends (for delete: the button, then the confirmation's verb). */
  send: () => Promise<void>;
  password: () => string;
  /** The body without the code. */
  plain: Record<string, unknown>;
}

const forms: Form[] = [
  {
    name: "change password",
    key: "PUT /api/auth/password",
    ok: () => new Response(null, { status: 204 }),
    open: async (routes) => {
      const fetch = stubApi({ "GET /api/auth/session": sessionOn, "GET /api/auth/second-factor": () => Response.json({ on: true, since: null, recoveryCodesLeft: 5 }), ...routes });
      render(<AccountCard />);
      await screen.findByLabelText(au().current);
      return fetch;
    },
    send: async () => {
      await type(screen.getByLabelText(au().current), "old password 123");
      await type(screen.getByLabelText(au().newPassword), "a brand new password");
      await type(screen.getByLabelText(au().repeat), "a brand new password");
      await tap(screen.getByRole("button", { name: au().submit }));
    },
    password: () => (screen.getByLabelText(au().current) as HTMLInputElement).value,
    plain: { currentPassword: "old password 123", newPassword: "a brand new password" },
  },
  {
    name: "download your data",
    key: "POST /api/account/export",
    ok: () => Response.json({ ticket: "t1", expiresAt: "2026-12-22T19:31:00Z" }),
    open: async (routes) => {
      vi.spyOn(download, "start").mockImplementation(() => undefined);
      const fetch = stubApi({ "GET /api/auth/session": sessionOn, ...routes });
      render(<ExportSettings />);
      await screen.findByLabelText(a().password);
      return fetch;
    },
    send: async () => {
      await type(screen.getByLabelText(a().password), "hunter2-hunter2");
      await tap(screen.getByRole("button", { name: a().export.submit }));
    },
    password: () => (screen.getByLabelText(a().password) as HTMLInputElement).value,
    plain: { password: "hunter2-hunter2", lang: "nl" },
  },
  {
    name: "delete the account",
    key: "POST /api/account/delete",
    ok: () => new Response(null, { status: 204 }),
    open: async (routes) => {
      vi.spyOn(nav, "to").mockImplementation(() => undefined);
      const fetch = stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account": () => Response.json({ delete: "ALLOWED" }), ...routes });
      render(<DeleteAccount />);
      await screen.findByLabelText(a().password);
      return fetch;
    },
    send: async () => {
      const pw = screen.getByLabelText(a().password) as HTMLInputElement;
      if (!pw.disabled) {
        await type(pw, "hunter2-hunter2");
        await tap(screen.getByRole("button", { name: a().delete.submit }));
      }
      await tap(screen.getByRole("button", { name: a().delete.confirmVerb }));
    },
    password: () => (screen.getByLabelText(a().password) as HTMLInputElement).value,
    plain: { password: "hunter2-hunter2" },
  },
];

const bodyOf = (fetch: ReturnType<typeof stubApi>, key: string, n = 0) => {
  const c = fetch.mock.calls.filter((x) => `${(x[1] as RequestInit | undefined)?.method ?? "GET"} ${x[0]}` === key);
  return { count: c.length, body: c[n] ? JSON.parse(String((c[n][1] as RequestInit).body)) : null };
};

beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.restoreAllMocks());

describe.each(forms)("$name", (form) => {
  it("without a second step: no code field, and the body is what it always was", async () => {
    const fetch = await form.open({ [form.key]: form.ok });
    expect(field()).toBeNull();
    await form.send();
    await waitFor(() => expect(bodyOf(fetch, form.key).count).toBe(1));
    expect(bodyOf(fetch, form.key).body).toEqual(form.plain);
  });

  it("SECOND_FACTOR_REQUIRED: the field appears under the password with the focus, nothing is said, the password stays", async () => {
    await form.open({ [form.key]: () => problem(401, "SECOND_FACTOR_REQUIRED") });
    await form.send();
    await waitFor(() => expect(field()).not.toBeNull());
    expect(field()).toHaveAttribute("autocomplete", "one-time-code");
    expect(field()).toHaveAttribute("inputmode", "numeric");
    expect(document.activeElement).toBe(field());
    expect(screen.queryByRole("alert")).toBeNull();
    expect(form.password()).not.toBe("");
  });

  it("with the code typed the same call is sent again with `code`", async () => {
    let n = 0;
    const fetch = await form.open({ [form.key]: () => (n++ === 0 ? problem(401, "SECOND_FACTOR_REQUIRED") : form.ok()) });
    await form.send();
    await waitFor(() => expect(field()).not.toBeNull());
    await type(field() as HTMLElement, "123 456");
    await form.send();
    await waitFor(() => expect(bodyOf(fetch, form.key).count).toBe(2));
    expect(bodyOf(fetch, form.key, 1).body).toEqual({ ...form.plain, code: "123456" });
  });

  it("the field open and empty: second.empty and nothing is sent", async () => {
    const fetch = await form.open({ [form.key]: () => problem(401, "SECOND_FACTOR_REQUIRED") });
    await form.send();
    await waitFor(() => expect(field()).not.toBeNull());
    act(() => (field() as HTMLElement).blur());
    await form.send();
    expect(await screen.findByRole("alert")).toHaveTextContent(s().empty);
    expect(bodyOf(fetch, form.key).count).toBe(1);
    expect(document.activeElement).toBe(field());
  });

  it("SECOND_FACTOR_INVALID: second.wrong, the code field empty and focused, the password stays", async () => {
    let n = 0;
    await form.open({ [form.key]: () => (n++ === 0 ? problem(401, "SECOND_FACTOR_REQUIRED") : problem(401, "SECOND_FACTOR_INVALID")) });
    await form.send();
    await waitFor(() => expect(field()).not.toBeNull());
    await type(field() as HTMLElement, "000000");
    act(() => (field() as HTMLElement).blur()); // a real tap on the button moves the focus away
    await form.send();
    expect(await screen.findByRole("alert")).toHaveTextContent(s().wrong);
    expect(field()?.value).toBe("");
    expect(document.activeElement).toBe(field());
    expect(form.password()).not.toBe("");
  });

  it("another refusal (a wrong password) empties the password and the code", async () => {
    let n = 0;
    await form.open({ [form.key]: () => (n++ === 0 ? problem(401, "SECOND_FACTOR_REQUIRED") : problem(401, "INVALID_CREDENTIALS")) });
    await form.send();
    await waitFor(() => expect(field()).not.toBeNull());
    await type(field() as HTMLElement, "123456");
    await form.send();
    await screen.findByRole("alert");
    expect(form.password()).toBe("");
    expect(field()?.value).toBe("");
  });
});
