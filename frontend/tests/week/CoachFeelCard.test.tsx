// ADR 0025 A24.6: the FEEL card ("Hoe ging het?") is a generic card: the server's title, one line, Opslaan / Niet nu.
// The messages are the scenario `coach-feel` of the fixture server, read from disk.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachChat } from "@/components/chat/CoachChat";
import { setActiveLang } from "@/lib/i18n";
import { json, profile, serve, TODAY, weekResponse, type Routes } from "./fixtures";

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date(`${TODAY}T10:00:00`) });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const FIXTURE = resolve(__dirname, "../../../tools/fixtures/coach-feel/GET_coach_messages.json");
const messages = (): unknown => JSON.parse(readFileSync(FIXTURE, "utf8"));
const routes = (extra: Routes = {}): Routes => ({
  "GET /api/coach/messages?limit=30": json(messages()),
  "GET /api/coach/profile": json(profile()),
  "GET /api/week": json(weekResponse()),
  ...extra,
});
const TITLE = "Hoe ging het? · Hardlopen, gisteren";

describe("the FEEL card of the coach-feel scenario", () => {
  it("renders the title, the one line and Opslaan / Niet nu through the generic card", async () => {
    serve(routes());
    render(<CoachChat />);
    const group = await screen.findByRole("group", { name: TITLE });
    expect(within(group).getByText("Ging goed")).toBeInTheDocument();
    expect(within(group).getAllByRole("button").map((b) => b.textContent)).toEqual(["Opslaan", "Niet nu"]);
  });

  it("Opslaan posts the accept once and shows the server's done text", async () => {
    const accept = vi.fn(() => json({ action: { id: 71, kind: "FEEL", status: "DONE", title: TITLE, lines: ["Ging goed"], confirmLabel: "Opslaan", dismissLabel: "Niet nu", doneText: "Opgeslagen bij je training.", refresh: ["today"] } }));
    serve(routes({ "POST /api/coach/actions/71/accept": accept }));
    render(<CoachChat />);
    await userEvent.click(await screen.findByRole("button", { name: "Opslaan" }));
    const group = await screen.findByRole("group", { name: TITLE });
    await waitFor(() => expect(group).toHaveTextContent("✓ Opgeslagen bij je training."));
    expect(within(group).queryByRole("button")).toBeNull();
    expect(accept).toHaveBeenCalledTimes(1);
  });
});
