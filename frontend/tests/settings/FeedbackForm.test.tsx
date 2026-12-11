// ADR 0032 section 9 (D88): the feedback form. fetch is mocked; readPhoto is mocked (jsdom has no canvas).
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FeedbackForm } from "@/components/settings/FeedbackForm";
import { dictionaryFor, setActiveLang } from "@/lib/i18n";
import { forgetPage, rememberPage } from "@/lib/lastPage";
import { PhotoInvalidError } from "@/lib/photo";
import { json, problem, serve, type Routes } from "../week/fixtures";

const read = vi.hoisted(() => vi.fn());
vi.mock("@/lib/photo", async (orig) => ({ ...(await orig<typeof import("@/lib/photo")>()), readPhoto: read }));

const BODY = { mimeType: "image/jpeg", data: "QUJD" };
const W = () => dictionaryFor("nl").feedback.words;

beforeEach(() => {
  setActiveLang("nl");
  forgetPage();
  read.mockReset();
  read.mockResolvedValue(BODY);
});
afterEach(() => vi.unstubAllGlobals());

const info = (over: Partial<{ available: boolean; screenshots: boolean; dailyLimit: number }> = {}) => json({ available: true, screenshots: true, dailyLimit: 5, ...over });
const routes = (post: Routes[string] = new Response(null, { status: 204 }), get = info()): Routes => ({ "GET /api/feedback": get, "POST /api/feedback": post });
const open = async (r: Routes = routes()) => {
  const fetch = serve(r);
  render(<FeedbackForm />);
  await screen.findByRole("textbox");
  return fetch;
};
const type = (s: string) => userEvent.type(screen.getByRole("textbox"), s);
const send = () => screen.getByRole("button", { name: W()["feedback.send"] });
const attach = async () => {
  await userEvent.upload(screen.getByTestId("feedback-input"), new File(["x"], "a.png", { type: "image/png" }));
  await screen.findByRole("button", { name: W()["feedback.screenshot.remove"] });
};
const posted = (fetch: ReturnType<typeof serve>) => {
  const call = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "POST");
  return call ? (JSON.parse(String((call[1] as RequestInit).body)) as Record<string, unknown>) : undefined;
};

describe("FeedbackForm", () => {
  it("Versturen is disabled for an empty or blank text", async () => {
    await open();
    expect(send()).toBeDisabled();
    await type("   ");
    expect(send()).toBeDisabled();
    await type("x");
    expect(send()).toBeEnabled();
  });

  it("the counter shows n/2000 and stops at 2000", async () => {
    await open();
    expect(screen.getByText("0/2000")).toBeInTheDocument();
    const box = screen.getByRole("textbox");
    expect(box).toHaveAttribute("maxlength", "2000");
    await userEvent.click(box);
    await userEvent.paste("a".repeat(2500));
    expect(screen.getByText("2000/2000")).toBeInTheDocument();
    expect((box as HTMLTextAreaElement).value).toHaveLength(2000);
  });

  it("the counter is announced politely only from 1900", async () => {
    await open();
    const live = () => document.querySelector(".fb-count")?.getAttribute("aria-live");
    expect(live()).toBe("off");
    await userEvent.click(screen.getByRole("textbox"));
    await userEvent.paste("a".repeat(1900));
    expect(live()).toBe("polite");
  });

  it("the request carries text, page from lastPage, appVersion and the screenshot and no other field", async () => {
    rememberPage("/workouts/4711");
    const fetch = await open();
    await type("Het werkt niet");
    await attach();
    await userEvent.click(send());
    await screen.findByText(W()["feedback.sent"]);
    expect(posted(fetch)).toEqual({ text: "Het werkt niet", page: "/workouts", appVersion: "0.1.0", screenshot: BODY });
  });

  it("the page memory never sends an id: a form opened after a deep page sends the first segment only", async () => {
    rememberPage("/day/2026-12-01");
    const fetch = await open();
    await type("x");
    await userEvent.click(send());
    await screen.findByText(W()["feedback.sent"]);
    expect(posted(fetch)?.page).toBe("/day");
    expect(JSON.stringify(posted(fetch))).not.toMatch(/2026|\d{3,}/);
  });

  it("page is null after a reload, and no screenshot member without one", async () => {
    const fetch = await open();
    await type("x");
    await userEvent.click(send());
    await screen.findByText(W()["feedback.sent"]);
    expect(posted(fetch)).toEqual({ text: "x", page: null, appVersion: "0.1.0" });
  });

  it("204 shows the sent line and Nog iets sturen clears the form", async () => {
    await open();
    await type("Hallo");
    await attach();
    await userEvent.click(send());
    const line = await screen.findByText("Bedankt, je feedback is binnen.");
    await waitFor(() => expect(line).toHaveFocus());
    expect(screen.queryByRole("textbox")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Nog iets sturen" }));
    expect(screen.getByRole("textbox")).toHaveValue("");
    expect(screen.queryByRole("button", { name: W()["feedback.screenshot.remove"] })).toBeNull();
    expect(screen.getByRole("button", { name: W()["feedback.screenshot.add"] })).toBeInTheDocument();
  });

  it("429 shows the limit with 5 and keeps the text and the screenshot", async () => {
    await open(routes(problem(429, "FEEDBACK_DAILY_LIMIT")));
    await type("Nog een");
    await attach();
    await userEvent.click(send());
    expect(await screen.findByRole("alert")).toHaveTextContent("Je hebt vandaag al 5 keer feedback gestuurd. Morgen kan het weer.");
    expect(screen.getByRole("textbox")).toHaveValue("Nog een");
    expect(screen.getByAltText(W()["feedback.screenshot.alt"])).toBeInTheDocument();
  });

  it("502 and a network error show FEEDBACK_FAILED and keep both", async () => {
    for (const post of [problem(502, "FEEDBACK_FAILED"), new Error("down")]) {
      const { unmount } = render(<></>);
      unmount();
      serve(routes(post));
      const view = render(<FeedbackForm />);
      await screen.findByRole("textbox");
      await type("Blijft staan");
      await attach();
      await userEvent.click(send());
      expect(await screen.findByRole("alert")).toHaveTextContent(W()["feedback.error.FEEDBACK_FAILED"]);
      expect(screen.getByRole("textbox")).toHaveValue("Blijft staan");
      expect(screen.getByAltText(W()["feedback.screenshot.alt"])).toBeInTheDocument();
      view.unmount();
    }
  });

  it("503 shows FEEDBACK_UNAVAILABLE", async () => {
    await open(routes(problem(503, "FEEDBACK_UNAVAILABLE")));
    await type("x");
    await userEvent.click(send());
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["feedback.error.FEEDBACK_UNAVAILABLE"]);
  });

  it("400 PHOTO_INVALID removes the screenshot and keeps the text", async () => {
    await open(routes(problem(400, "PHOTO_INVALID")));
    await type("Met plaatje");
    await attach();
    await userEvent.click(send());
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["feedback.error.PHOTO_INVALID"]);
    expect(screen.queryByAltText(W()["feedback.screenshot.alt"])).toBeNull();
    expect(screen.getByRole("textbox")).toHaveValue("Met plaatje");
  });

  it("an unreadable pick shows PHOTO_INVALID and no screenshot", async () => {
    read.mockRejectedValue(new PhotoInvalidError());
    await open();
    await userEvent.upload(screen.getByTestId("feedback-input"), new File(["x"], "a.png", { type: "image/png" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(W()["feedback.error.PHOTO_INVALID"]);
  });

  it("typing again clears the error line", async () => {
    await open(routes(problem(502, "FEEDBACK_FAILED")));
    await type("x");
    await userEvent.click(send());
    await screen.findByRole("alert");
    await type("y");
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("the warning is shown next to the picker before and after a pick", async () => {
    await open();
    const warning = () => screen.getByText(W()["feedback.screenshot.warning"]);
    expect(warning()).toBeInTheDocument();
    expect(warning().previousElementSibling).toContainElement(screen.getByRole("button", { name: W()["feedback.screenshot.add"] }));
    await attach();
    expect(warning().previousElementSibling).toContainElement(screen.getByRole("button", { name: W()["feedback.screenshot.remove"] }));
    expect(screen.getByText(W()["feedback.sends"])).toBeInTheDocument();
  });

  it("no picker and no warning when screenshots is false", async () => {
    await open(routes(undefined, info({ screenshots: false })));
    expect(screen.queryByTestId("feedback-input")).toBeNull();
    expect(screen.queryByText(W()["feedback.screenshot.warning"])).toBeNull();
    expect(screen.queryByRole("button", { name: W()["feedback.screenshot.add"] })).toBeNull();
  });

  it("the picker takes any image from the library and never asks for the camera", async () => {
    await open();
    const input = screen.getByTestId("feedback-input");
    expect(input).toHaveAttribute("accept", "image/*");
    expect(input).not.toHaveAttribute("capture");
  });

  it("nothing is written to web storage", async () => {
    const local = vi.spyOn(Storage.prototype, "setItem");
    await open();
    await type("Privé tekst");
    await attach();
    await userEvent.click(send());
    await screen.findByText(W()["feedback.sent"]);
    expect(local).not.toHaveBeenCalled();
    expect(window.localStorage.length + window.sessionStorage.length).toBe(0);
    local.mockRestore();
  });

  it("200 % at 320 px without horizontal scroll: the form CSS has no fixed width or height that could widen it", () => {
    // jsdom does no layout; the browser check is tools/screenshot.mjs at 320 px (exit 1 on overflow).
    const css = readFileSync(join(__dirname, "../../components/settings/feedback.css"), "utf8");
    expect(css).not.toMatch(/(?<!max-)(?<!min-)width:\s*\d+(px|rem)/);
    expect(css).not.toMatch(/(?<!max-)(?<!min-)(?<!line-)height:\s*\d+px/);
    expect(css).toMatch(/\.fb-shotrow\s*\{[^}]*flex-wrap:\s*wrap/);
    expect(css).toMatch(/\.fb-text\s*\{[^}]*width:\s*100%/);
  });
});
