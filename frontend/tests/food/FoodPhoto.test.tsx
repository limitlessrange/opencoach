import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { setActiveLang } from "@/lib/i18n";
import { PhotoInvalidError } from "@/lib/photo";
import { json, problem, serve, type Routes } from "./fixtures";

const read = vi.hoisted(() => vi.fn());
vi.mock("@/lib/photo", async (orig) => ({ ...(await orig<typeof import("@/lib/photo")>()), readPhoto: read }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

const BODY = { mimeType: "image/jpeg", data: "QUJD" };

beforeEach(() => {
  setActiveLang("nl");
  read.mockReset();
  read.mockResolvedValue(BODY);
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T08:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
});

const base = (extra: Routes = {}): Routes => ({
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  ...extra,
});
const estimate = (over = {}) => ({
  items: [
    { name: "Pindakaas", amount: 15, unit: "g", kcal: 94, proteinG: 3.8, carbsG: 2, fatG: 7.5, product: { code: "8710400123456", name: "Pindakaas", brand: "Calvé" } },
    { name: "Volkoren boterham", amount: 1, unit: "serving", kcal: 110, proteinG: 4.5, carbsG: 19, fatG: 1.5, product: null },
  ],
  dropped: 0,
  assumption: "Ik ging uit van 1 boterham met 1 eetlepel pindakaas (~15 g).",
  ...over,
});
const open = async () => {
  render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await screen.findByLabelText("Wat heb je gegeten?");
};
const attach = async () => {
  await userEvent.upload(screen.getByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
  await screen.findByRole("button", { name: "Foto weghalen" });
};
const estimateBody = (fetch: ReturnType<typeof serve>) => {
  const call = fetch.mock.calls.find((c) => String(c[0]) === "/api/food/estimate");
  return call ? JSON.parse(String((call[1] as RequestInit).body)) : undefined;
};

describe("Beschrijven with a photo (ADR 0029)", () => {
  it("has an outlined Foto button with the camera (#313: not a heading) and 'Schat in' is the only primary", async () => {
    serve(base());
    await open();
    const photo = screen.getByRole("button", { name: "Foto" });
    expect(photo).toHaveClass("wk-outline");
    expect(photo.querySelector("svg[aria-hidden]")).not.toBeNull();
    expect(photo).not.toHaveClass("wk-primary");
    expect(document.querySelectorAll(".wk-primary")).toHaveLength(1); // D6: one ink button
    expect(screen.getByTestId("photo-input")).toHaveAttribute("capture", "environment");
    expect(screen.getByTestId("photo-input")).toHaveAttribute("accept", "image/*");
  });

  it("while the picked photo is prepared the slot says 'Foto voorbereiden…' and 'Schat in' waits", async () => {
    serve(base());
    let done: (b: typeof BODY) => void = () => undefined;
    read.mockReturnValue(new Promise((resolve) => (done = resolve)));
    await open();
    await userEvent.upload(screen.getByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));

    expect(await screen.findByText("Foto voorbereiden…")).toHaveAttribute("role", "status");
    expect(screen.getByRole("button", { name: "Schat in" })).toBeDisabled();

    done(BODY);
    await screen.findByRole("button", { name: "Foto weghalen" });
    expect(screen.queryByText("Foto voorbereiden…")).toBeNull();
    expect(screen.getByRole("button", { name: "Schat in" })).toBeEnabled();
  });

  it("a picked photo shows a removable thumbnail and the photo privacy line; removing it brings the text line back", async () => {
    serve(base());
    await open();
    await waitFor(() => expect(screen.getByText(/Je beschrijving gaat naar Google Gemini/)).toBeInTheDocument());
    await attach();
    expect(document.querySelector(".ph-thumb img")).toHaveAttribute("src", "data:image/jpeg;base64,QUJD");
    expect(screen.getByText("Je foto gaat naar Google Gemini om te schatten en wordt niet bewaard.")).toBeInTheDocument();
    expect(screen.queryByText(/Je beschrijving gaat naar/)).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Foto weghalen" }));
    expect(document.querySelector(".ph-thumb")).toBeNull();
    expect(screen.getByText(/Je beschrijving gaat naar Google Gemini/)).toBeInTheDocument();
  });

  it("'Schat in' works with a photo and no text: POST {text:'', language, photo:{mimeType, data}}", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()) }));
    await open();
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
    expect(estimateBody(fetch)).toEqual({ text: "", language: "nl", photo: BODY });
  });

  it("text and photo go together; without a photo the body has no photo key and text under 3 characters still says too short", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()) }));
    await open();
    await userEvent.type(screen.getByLabelText("Wat heb je gegeten?"), "ab");
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByText(/te kort|minstens/i)).toBeInTheDocument();
    expect(estimateBody(fetch)).toBeUndefined();
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    await screen.findByRole("heading", { name: "Schatting van de coach" });
    expect(estimateBody(fetch)).toEqual({ text: "ab", language: "nl", photo: BODY });
  });

  it("the result shows the assumption as a quiet line and marks the Open Food Facts item only", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()) }));
    await open();
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByText("Ik ging uit van 1 boterham met 1 eetlepel pindakaas (~15 g).")).toBeInTheDocument();
    const items = screen.getAllByRole("listitem").filter((li) => li.classList.contains("fa-item"));
    expect(items).toHaveLength(2);
    expect(items[0].querySelector(".fa-itemline")?.textContent).toContain("uit Open Food Facts");
    expect(items[1].querySelector(".fa-itemline")?.textContent).not.toContain("Open Food Facts");
  });

  it("a text-only estimate shows no assumption line and no product marker", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate({ assumption: null, items: [{ name: "Appel", amount: 1, unit: "serving", kcal: 95, proteinG: 0.5, carbsG: 21, fatG: 0.3 }] })) }));
    await open();
    await userEvent.type(screen.getByLabelText("Wat heb je gegeten?"), "een appel");
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    await screen.findByRole("heading", { name: "Schatting van de coach" });
    expect(document.querySelector(".fa-assume")).toBeNull();
    expect(screen.queryByText(/uit Open Food Facts/)).toBeNull(); // the privacy sentence names Open Food Facts too
  });

  it("PHOTO_INVALID shows photo.invalid; PHOTO_UNSUPPORTED shows photo.unsupported", async () => {
    let code = "PHOTO_INVALID";
    serve(base({ "POST /api/food/estimate": (() => problem(code === "PHOTO_INVALID" ? 400 : 422, code)) as () => Response }));
    await open();
    await attach();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze foto kan ik niet lezen. Probeer een andere.");
    code = "PHOTO_UNSUPPORTED";
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("Je taalmodel kan geen foto's lezen. Beschrijf het in tekst."));
  });

  it("a file that cannot be read shows photo.invalid and attaches nothing", async () => {
    read.mockRejectedValue(new PhotoInvalidError());
    serve(base());
    await open();
    await userEvent.upload(screen.getByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze foto kan ik niet lezen. Probeer een andere.");
    expect(document.querySelector(".ph-thumb")).toBeNull();
  });

  it("English words", async () => {
    setActiveLang("en");
    serve(base({ "POST /api/food/estimate": json(estimate()) }));
    render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
    await userEvent.click(screen.getByRole("radio", { name: "Describe" }));
    await screen.findByRole("button", { name: "Photo" });
    await userEvent.upload(screen.getByTestId("photo-input"), new File(["x"], "a.jpg", { type: "image/jpeg" }));
    expect(await screen.findByRole("button", { name: "Remove photo" })).toBeInTheDocument();
    expect(await screen.findByText("Your photo goes to Google Gemini for the estimate and is not kept.")).toBeInTheDocument();
  });
});
