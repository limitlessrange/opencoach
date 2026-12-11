// Batch 8 / I1 (D89): a mark stays on the line of its word: the mark and the next part's first word share one
// no-wrap `.mk-join`; text content and spoken text are unchanged.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openToday } from "../ui/openToday";
import { RichText } from "@/components/status/Glyphs";
import { TodayView } from "@/components/status/TodayView";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { becauseLine, plain, type Rich } from "@/lib/status";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

beforeEach(openToday);
afterEach(() => vi.unstubAllGlobals());

const html = (rich: Rich) => {
  const { container } = render(<p>{<RichText rich={rich} />}</p>);
  return container.querySelector("p") as HTMLElement;
};

describe("D89 RichText mark join", () => {
  it("the B23 line puts the mark and the bold first word in one .mk-join, the rest bold after it", () => {
    const p = html(["Vooral door ", { mark: "hrv" }, { b: "HRV onder je normaal" }, "."]);
    const join = p.querySelectorAll(".mk-join");
    expect(join).toHaveLength(1);
    expect(join[0].querySelector(".mk")).not.toBeNull();
    expect(join[0].querySelector("b")?.textContent).toBe("HRV");
    expect(join[0].nextSibling?.nodeName).toBe("B");
    expect(join[0].nextSibling?.textContent).toBe(" onder je normaal");
    expect(p.textContent).toBe("Vooral door HRV onder je normaal.");
  });

  it("a two-mover line joins both marks", () => {
    const p = html([{ mark: "hrv" }, " HRV en ", { mark: "rhr" }, " rusthartslag"]);
    const join = p.querySelectorAll(".mk-join");
    expect(join).toHaveLength(2);
    expect(join[0].textContent).toBe(" HRV");
    expect(join[1].textContent).toBe(" rusthartslag");
  });

  it("a one-word part is joined whole and leaves no empty remainder", () => {
    const p = html([{ mark: "load" }, { b: "belasting" }]);
    const join = p.querySelector(".mk-join");
    expect(join?.querySelector("b")?.textContent).toBe("belasting");
    expect(p.querySelectorAll("b")).toHaveLength(1);
  });

  it("leading spaces join too (the Al bekend row), severity marks included", () => {
    const p = html([{ sev: "MILD" }, " knie · rest"]);
    const join = p.querySelector(".mk-join");
    expect(join?.querySelector(".sev")).not.toBeNull();
    expect(join?.textContent).toBe(" knie");
    expect(p.textContent).toBe(" knie · rest");
  });

  it("a mark with nothing after it renders as before", () => {
    const p = html(["x ", { mark: "hrv" }]);
    expect(p.querySelector(".mk-join")).toBeNull();
    expect(p.querySelector(".mk")).not.toBeNull();
  });

  it("Vandaag: the because line joins the mark, text and link label unchanged", async () => {
    setActiveLang("nl");
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => Promise.resolve(path === "/api/status" ? json(f.behindNormal) : path === "/api/home" ? json(f.homeFor(f.behindNormal)) : json({ code: "NOT_MOCKED" }, 404))),
    );
    const { container } = render(<TodayView />);
    await screen.findByRole("link", { name: "Vooral door HRV onder je normaal. Opent Herstel." });
    await waitFor(() => expect(container.querySelectorAll(".v3-because .mk-join")).toHaveLength(1));
    const join = container.querySelector(".v3-because .mk-join");
    expect(join?.querySelector("b")?.textContent).toBe("HRV");
    expect(join?.nextElementSibling?.textContent).toBe(" onder je normaal");
    // the spoken/plain text is the line's words, with or without the join
    expect(plain(becauseLine(dictionaries.nl.status, f.behindNormal))).toBe("Vooral door HRV onder je normaal.");
    expect(container.querySelector(".v3-because")?.textContent).toContain("Vooral door HRV onder je normaal.");
  });
});
