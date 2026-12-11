import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { setActiveLang } from "@/lib/i18n";
import { json, problem, profile, serve, TODAY, weekResponse, type Routes } from "./fixtures";

const read = vi.hoisted(() => vi.fn());
vi.mock("@/lib/photo", async (orig) => ({ ...(await orig<typeof import("@/lib/photo")>()), readPhoto: read }));

const BODY = { mimeType: "image/jpeg", data: "QUJD" };

beforeEach(() => {
  setActiveLang("nl");
  read.mockReset();
  read.mockResolvedValue(BODY);
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const reply = { id: 9, role: "COACH", text: "Ik zie pasta.", createdAt: `${TODAY}T10:00:05`, proposalIds: [], kind: "TEXT", actions: [], links: [], photo: false };
const routes = (messages: unknown[] = [], extra: Routes = {}): Routes => ({
  "GET /api/coach/messages?limit=30": json({ messages, hasMore: false }),
  "GET /api/coach/profile": json(profile()),
  "GET /api/week": json(weekResponse()),
  "POST /api/coach/messages": json({ reply, proposals: [] }),
  ...extra,
});
const attach = async () => {
  await userEvent.upload(await screen.findByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
  await screen.findByRole("button", { name: "Foto weghalen" });
};
const postBody = (fetch: ReturnType<typeof serve>) => {
  const call = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "POST" && String(c[0]) === "/api/coach/messages");
  return call ? JSON.parse(String((call[1] as RequestInit).body)) : undefined;
};

describe("Coach composer with a photo (ADR 0029)", () => {
  it("a photo button (Plain) and a removable thumbnail; Stuur appears with only a photo", async () => {
    serve(routes());
    render(<CoachChat />);
    const button = await screen.findByRole("button", { name: "Foto" });
    expect(button).toHaveClass("wk-textbtn");
    expect(document.querySelector(".ch-send")).toBeDisabled();
    await attach();
    expect(document.querySelector(".ph-thumb img")).toHaveAttribute("src", "data:image/jpeg;base64,QUJD");
    expect(screen.getByRole("button", { name: "Stuur" })).toBeEnabled();
    await userEvent.click(screen.getByRole("button", { name: "Foto weghalen" }));
    expect(document.querySelector(".ph-thumb")).toBeNull();
    expect(document.querySelector(".ch-send")).toBeDisabled();
  });

  it("sends {text, photo} (photo alone with empty text), shows the foto marker and never an image, and clears the photo", async () => {
    const fetch = serve(routes());
    const { container } = render(<CoachChat />);
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await screen.findByText("Ik zie pasta.");
    expect(postBody(fetch)).toEqual({ text: "", language: "nl", photo: BODY });
    const mine = container.querySelector("[data-role=USER]") as HTMLElement;
    expect(within(mine).getByText("foto")).toBeInTheDocument();
    expect(mine.querySelector("img")).toBeNull();
    expect(document.querySelector(".ph-thumb")).toBeNull();
  });

  it("text and photo together; a following text-only message carries no photo", async () => {
    const fetch = serve(routes());
    render(<CoachChat />);
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Dit was mijn lunch");
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await screen.findByText("Ik zie pasta.");
    expect(postBody(fetch)).toEqual({ text: "Dit was mijn lunch", language: "nl", photo: BODY });
    fetch.mockClear();
    await userEvent.type(screen.getByRole("textbox", { name: "Bericht aan je coach" }), "Dank");
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    await waitFor(() => expect(postBody(fetch)).toEqual({ text: "Dank", language: "nl" }));
  });

  it("a stored user message with photo: true shows the marker and the text without the [foto] prefix", async () => {
    serve(routes([{ id: 3, role: "USER", text: "[foto] Dit was mijn lunch.", photo: true, createdAt: `${TODAY}T08:00:00`, proposalIds: [], kind: "TEXT", actions: [], links: [] }]));
    const { container } = render(<CoachChat />);
    const mine = (await waitFor(() => {
      const el = container.querySelector("[data-role=USER]");
      expect(el).not.toBeNull();
      return el;
    })) as HTMLElement;
    expect(within(mine).getByText("foto")).toBeInTheDocument();
    expect(mine.textContent).toContain("Dit was mijn lunch.");
    expect(mine.textContent).not.toContain("[foto]");
  });

  it("a stored message without a photo shows no marker", async () => {
    serve(routes([{ id: 3, role: "USER", text: "Hoi", photo: false, createdAt: `${TODAY}T08:00:00`, proposalIds: [], kind: "TEXT", actions: [], links: [] }]));
    const { container } = render(<CoachChat />);
    await screen.findByText("Hoi");
    expect(container.querySelector(".ch-photo")).toBeNull();
  });

  it("PHOTO_UNSUPPORTED: the text goes back to the composer without the photo, with photo.unsupported", async () => {
    serve(routes([], { "POST /api/coach/messages": problem(422, "PHOTO_UNSUPPORTED") }));
    render(<CoachChat />);
    await userEvent.type(await screen.findByRole("textbox", { name: "Bericht aan je coach" }), "Mijn lunch");
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Stuur" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Je taalmodel kan geen foto's lezen. Beschrijf het in tekst.");
    expect(screen.getByRole("textbox", { name: "Bericht aan je coach" })).toHaveValue("Mijn lunch");
    expect(document.querySelector(".ph-thumb")).toBeNull();
    expect(document.querySelector("[data-role=USER]")).toBeNull();
  });

  it("an unreadable file shows photo.invalid and attaches nothing", async () => {
    const { PhotoInvalidError } = await import("@/lib/photo");
    read.mockRejectedValue(new PhotoInvalidError());
    serve(routes());
    render(<CoachChat />);
    await userEvent.upload(await screen.findByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze foto kan ik niet lezen. Probeer een andere.");
    expect(document.querySelector(".ph-thumb")).toBeNull();
  });
});
