import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachPage } from "@/components/chat/CoachPage";
import { setActiveLang } from "@/lib/i18n";
import { json, problem, profile, serve, TODAY, weekResponse } from "./fixtures";

const replace = vi.fn();
let search = "intent=checkin";
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push: vi.fn() }),
  usePathname: () => "/coach",
  useSearchParams: () => new URLSearchParams(search),
}));

beforeEach(() => {
  setActiveLang("nl");
  replace.mockClear();
  search = "intent=checkin";
});
afterEach(() => vi.unstubAllGlobals());

const ask = { id: 8, role: "COACH", text: "Hoe voel je je vandaag?", createdAt: `${TODAY}T10:00:00`, proposalIds: [], kind: "TEXT" };
const routes = (open: Response) => ({
  "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }),
  "GET /api/coach/profile": json(profile()),
  "GET /api/week": json(weekResponse()),
  "POST /api/coach/messages/open": open,
});

describe("Coach page: the check-in intent is spent once the open call settled", () => {
  it.each([
    ["a reply", json({ reply: ask, proposals: [] })],
    ["null", json({ reply: null, proposals: [] })],
    ["a failure", problem(502, "COACH_FAILED")],
  ])("drops ?intent= with router.replace('/coach') after %s", async (_n, open) => {
    serve(routes(open));
    render(<CoachPage />);
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/coach"));
    expect(replace).toHaveBeenCalledTimes(1);
  });

  it("does not touch the URL without the intent", async () => {
    search = "";
    serve(routes(json({ reply: ask, proposals: [] })));
    render(<CoachPage />);
    await screen.findByRole("log");
    expect(replace).not.toHaveBeenCalled();
  });
});
