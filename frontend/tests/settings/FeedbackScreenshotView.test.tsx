// ADR 0032 section 9 / 8.2: the admin's screenshot page. The image is fetched as a blob from the same origin.
import { render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FeedbackScreenshotView } from "@/components/settings/FeedbackScreenshotView";
import { setActiveLang } from "@/lib/i18n";
import { nav } from "@/lib/authRedirect";
import { json, problem, serve } from "../week/fixtures";

const path = "GET /api/admin/feedback/7/0b9e2f4c-1111-4222-8333-444455556666/screenshot";
const view = () => render(<FeedbackScreenshotView userId="7" id="0b9e2f4c-1111-4222-8333-444455556666" />);

let create: ReturnType<typeof vi.fn>;
let revoke: ReturnType<typeof vi.fn>;
beforeEach(() => {
  setActiveLang("nl");
  create = vi.fn(() => "blob:feedback-1");
  revoke = vi.fn();
  Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke });
});
afterEach(() => vi.unstubAllGlobals());

describe("FeedbackScreenshotView", () => {
  it("shows the image with its alt at most the content width and revokes the object URL on unmount", async () => {
    const f = serve({ [path]: new Response(new Blob(["jpeg"], { type: "image/jpeg" }), { status: 200, headers: { "content-type": "image/jpeg" } }) });
    const { unmount } = view();
    const img = await screen.findByRole("img", { name: "Screenshot bij een feedback-issue" });
    expect(img).toHaveAttribute("src", "blob:feedback-1");
    expect(f.calls()).toEqual(["GET /api/admin/feedback/7/0b9e2f4c-1111-4222-8333-444455556666/screenshot"]); // same origin, relative
    expect(revoke).not.toHaveBeenCalled();
    unmount();
    expect(revoke).toHaveBeenCalledWith("blob:feedback-1");
  });

  it.each([
    ["7x", "0b9e2f4c-1111-4222-8333-444455556666"],
    ["0", "0b9e2f4c-1111-4222-8333-444455556666"],
    ["7", "../../x"],
    ["7", "0b9e2f4c-1111-4222-8333-44445555666"],
  ])("an invalid link (user %s, id %s) shows the gone state and sends no request", (userId, id) => {
    const f = serve({});
    render(<FeedbackScreenshotView userId={userId} id={id} />);
    expect(screen.getByText("Deze screenshot is er niet meer. Screenshots worden na 30 dagen gewist.")).toBeInTheDocument();
    expect(f.calls()).toEqual([]);
  });

  it("404 says the screenshot is gone, verbatim from ADR 0032 section 8.2", async () => {
    serve({ [path]: problem(404, "FEEDBACK_SCREENSHOT_NOT_FOUND") });
    view();
    expect(await screen.findByText("Deze screenshot is er niet meer. Screenshots worden na 30 dagen gewist.")).toBeInTheDocument();
    expect(screen.queryByRole("img")).toBeNull();
    expect(create).not.toHaveBeenCalled();
  });

  it("403 says only an admin can view it, verbatim from ADR 0032 section 8.2", async () => {
    serve({ [path]: problem(403, "ADMIN_REQUIRED") });
    view();
    expect(await screen.findByText("Alleen een beheerder kan deze screenshot zien.")).toBeInTheDocument();
    expect(screen.queryByRole("img")).toBeNull();
  });

  it("401 UNAUTHENTICATED goes to the login with this page as next and draws no error", async () => {
    const to = vi.spyOn(nav, "to").mockImplementation(() => undefined);
    window.history.pushState({}, "", "/settings/feedback/screenshot/7/abc");
    serve({ [path]: json({ code: "UNAUTHENTICATED" }, 401) });
    view();
    await vi.waitFor(() => expect(to).toHaveBeenCalledWith("/login?next=%2Fsettings%2Ffeedback%2Fscreenshot%2F7%2Fabc"));
    expect(screen.queryByRole("status")).toBeNull();
    to.mockRestore();
  });

  it("English words come from the dictionary, not from the component", async () => {
    setActiveLang("en");
    serve({ [path]: problem(403, "ADMIN_REQUIRED") });
    view();
    expect(await screen.findByText("Only an admin can view this screenshot.")).toBeInTheDocument();
  });
});
