// ADR 0028 section 3: "Reageer" on the Vandaag coach note goes to /coach?focus=composer; the composer is focused once it exists
// and the flag is dropped (router.replace) so a reload does not steal focus again.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CoachPage } from "@/components/chat/CoachPage";
import { setActiveLang } from "@/lib/i18n";
import { expectGlobalActions } from "../ui/globalActions";
import { json, profile, serve, weekResponse } from "./fixtures";

const replace = vi.fn();
let search = "focus=composer";
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push: vi.fn() }),
  usePathname: () => "/coach",
  useSearchParams: () => new URLSearchParams(search),
}));

beforeEach(() => {
  setActiveLang("nl");
  replace.mockClear();
  search = "focus=composer";
});
afterEach(() => vi.unstubAllGlobals());

const routes = {
  "GET /api/coach/messages?limit=30": json({ messages: [], hasMore: false }),
  "GET /api/coach/profile": json(profile()),
  "GET /api/week": json(weekResponse()),
};

describe("Coach page: ?focus=composer", () => {
  it("focuses the composer once the chat is ready, then drops the flag", async () => {
    serve(routes);
    render(<CoachPage />);
    const field = await screen.findByRole("textbox");
    await waitFor(() => expect(field).toHaveFocus());
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/coach"));
    expect(replace).toHaveBeenCalledTimes(1);
  });

  it("is a tab root (ADR 0028 section 1): the title, no back link to Week", async () => {
    search = "";
    serve(routes);
    render(<CoachPage />);
    await screen.findByRole("textbox");
    expect(screen.getByRole("heading", { level: 1, name: "Coach" })).toBeInTheDocument();
    expect(document.querySelector(".ui-back")).toBeNull();
    expect(screen.queryByRole("link", { name: /Week/ })).toBeNull();
  });

  it("has the global actions + and Instellingen in its header, once (ADR 0028 item 7)", async () => {
    search = "";
    serve(routes);
    render(<CoachPage />);
    await screen.findByRole("textbox");
    expectGlobalActions();
  });

  it("without the flag the composer is not focused and the URL is left alone", async () => {
    search = "";
    serve(routes);
    render(<CoachPage />);
    const field = await screen.findByRole("textbox");
    expect(field).not.toHaveFocus();
    expect(replace).not.toHaveBeenCalled();
  });
});
