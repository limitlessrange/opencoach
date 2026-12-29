// V5-2 web polish (docs/design/v5/system.md §5, §7 amendment, §15.6): tile numerals, the top line's separator, the Kracht row's
// late answer, and the empty Eten / Gewicht pages. The coach note eyebrow is in CoachNote.test.tsx, the coach-off state in
// week/CoachChat.test.tsx.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { TopLine } from "@/components/status/SyncControl";
import { SeenCard } from "@/components/status/SeenCard";
import { TILE_FLOOR, TileValue, fitScale, sharedScale, stepDown, tileSegments } from "@/components/status/TileValue";
import { Fits } from "@/components/status/VerdictHeader";
import { forgetStrengthHint, StrengthLine, TodayView } from "@/components/status/TodayView";
import { WeightView } from "@/components/weight/WeightView";
import { setActiveLang } from "@/lib/i18n";
import { noBreak } from "@/lib/planWeek";
import { localTime } from "@/lib/status";
import { emptyDay, history, day as foodDay, json as fjson, pageWidth, serve as serveRoutes, type Routes } from "../food/fixtures";
import * as f from "../fixtures/status";
import { fixtures } from "../strength/helpers";
import { NO_WEIGHT, nextWeek, profile, weekResponse, weight } from "../week/fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const css = (file: string) => readFileSync(resolve(__dirname, "../../", file), "utf8");

beforeEach(() => {
  setActiveLang("nl");
  forgetStrengthHint();
});
afterEach(() => {
  vi.unstubAllGlobals();
  delete document.documentElement.dataset.display;
  Reflect.deleteProperty(HTMLElement.prototype, "scrollWidth");
  Reflect.deleteProperty(HTMLElement.prototype, "clientWidth");
});

// ------------------------------------------------------------------------------------------------------------- tiles

describe("V5-2 tiles: the numeral is `stat`, tabular, one line, steps down 8 % to 70 %", () => {
  it("splits a tile value into the numeral line and secondary lines, dropping the list separators", () => {
    expect(tileSegments([{ b: "84,2 kg" }, " · ", { ib: "nog 4,5 kg tot 80,0 kg" }])).toEqual({ big: { text: "84,2 kg", ib: false }, subs: [{ text: "nog 4,5 kg tot 80,0 kg", ib: true }] });
    expect(tileSegments([{ ib: "Nog 820 kcal · " }, { ib: "nog 48 g eiwit" }])).toEqual({ big: { text: "Nog 820 kcal", ib: true }, subs: [{ text: "nog 48 g eiwit", ib: true }] });
    expect(tileSegments([{ mark: "load" }])).toBeNull(); // a mark has no tile form
  });

  it("steps down by 8 % while the value would wrap and never below 70 %", () => {
    expect(stepDown(1)).toBe(0.92);
    expect(stepDown(0.92)).toBe(0.84);
    expect(stepDown(0.76)).toBe(TILE_FLOOR);
    expect(fitScale(() => true)).toBe(1);
    expect(fitScale((s) => s <= 0.84)).toBe(0.84);
    expect(fitScale(() => false)).toBe(TILE_FLOOR);
  });

  const seg = { big: { text: "1.240 kcal", ib: false }, subs: [] };
  const wide = (min: number) => {
    // the value is too wide until the scale is at or below `min`
    Object.defineProperty(HTMLElement.prototype, "scrollWidth", { configurable: true, get(this: HTMLElement) { return Number(this.style.getPropertyValue("--tile-scale")) <= min ? 100 : 200; } });
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get: () => 150 });
  };

  it("the rendered numeral takes the first scale that fits (it wraps at 1, 0.92 and 0.84; fits at 0.76)", () => {
    wide(0.8);
    const { container } = render(<TileValue seg={seg} joined="1.240 kcal" />);
    const big = container.querySelector(".v5-tile-big") as HTMLElement;
    expect(big).toHaveClass("num");
    expect(big.getAttribute("data-scale")).toBe("0.76");
    expect(big.style.getPropertyValue("--tile-scale")).toBe("0.76");
  });

  it("never goes below 70 %, and at a large text size it stays at full size (the tiles stack and may wrap)", () => {
    wide(0);
    const small = render(<TileValue seg={seg} joined="a" />);
    expect(small.container.querySelector(".v5-tile-big")?.getAttribute("data-scale")).toBe("0.7");
    small.unmount();
    document.documentElement.dataset.display = "large";
    const large = render(<TileValue seg={seg} joined="b" />);
    expect(large.container.querySelector(".v5-tile-big")?.getAttribute("data-scale")).toBe("1");
  });

  it("the stylesheet pins `stat` (scaled), one line, ink2 secondary, wrapping at large text", () => {
    const status = css("components/status/status.css");
    expect(status).toMatch(/\.v5-tile-big \{ font-size: calc\(var\(--fs-stat\) \* var\(--tile-scale, 1\)\);[^}]*white-space: nowrap/);
    expect(status).toMatch(/\.v5-tile-sub \{[^}]*color: var\(--ink2\)/);
    expect(status).toMatch(/html\[data-display="large"\] \.v5-tile-big \{ white-space: normal/);
  });

  it("Vandaag's Eten and Gewicht tiles carry the numeral line (num) over ink2 lines, the tile colours untouched", async () => {
    const s = f.morning;
    vi.stubGlobal(
      "fetch",
      vi.fn((path: string) => {
        const r =
          path === "/api/status" ? json(s) : path === "/api/home" ? json(f.homeFor(s)) : path === "/api/coach/note" ? json({ status: "NONE" }) : path.startsWith("/api/week") ? json(path.includes("?week=") ? nextWeek() : weekResponse()) : path === "/api/weight" ? json(weight()) : path === "/api/strength" ? json(fixtures.empty) : path === "/api/food" || path.startsWith("/api/food?") ? json(foodDay()) : json({ code: "NOT_MOCKED" }, 404);
        return Promise.resolve(r);
      }),
    );
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(container.querySelectorAll(".v5-tiles .v5-tile-big.num")).toHaveLength(2));
    const [food, kg] = Array.from(container.querySelectorAll(".v5-tiles .v3-fit[data-domain]"));
    expect(food.querySelector(".v5-tile-big")?.textContent).toMatch(/kcal/);
    expect(food.querySelectorAll(".v5-tile-sub").length).toBeGreaterThan(0);
    expect(kg.querySelector(".v5-tile-big")?.textContent).toBe("84,2 kg");
    expect(food).toHaveClass("m-food");
    expect(kg).toHaveClass("m-weight");
  });
});

// --------------------------------------------------------------------------------------------------------- top line

describe("V5-2 top line: the separator is never last on a line", () => {
  const s = { date: "2026-12-08", lastSyncedAt: "2026-12-08T09:24:00Z" };

  /** The line as a wide page draws it: the phone's short date is there too, and the stylesheet hides it. */
  const wide = (container: HTMLElement): HTMLElement => {
    const p = container.querySelector(".v3-date") as HTMLElement;
    p.querySelector(".v4-date[data-short]")?.remove();
    return p;
  };

  it.each([
    ["nl", "Donderdag 24 december", "Donderdag 24 dec"],
    ["en", "Thursday 24 December", "Thursday 24 Dec"],
  ] as const)("#175 - on a phone the month is short, on a wider page it is whole (%s)", (lang, long, short) => {
    setActiveLang(lang);
    const { container } = render(<TopLine s={{ ...s, date: "2026-12-24" }} onSynced={async () => true} />);
    expect(Array.from(container.querySelectorAll(".v4-date")).map((d) => [d.hasAttribute("data-short"), d.textContent])).toEqual([[false, long], [true, noBreak(short)]]); // #344: the day keeps its month where the date takes two lines
    expect(noBreak(short)).not.toBe(short);
    const status = css("components/status/status.css");
    expect(status).toMatch(/\.v4-date\[data-short\] \{ display: none; \}/);
    expect(status).toMatch(/@media \(max-width: 43\.749rem\) \{\n\s*\.v3-top (?:[^\n]*\n)+?\s*\.v3-top \.v4-date:not\(\[data-short\]\) \{ display: none; \}\n\s*\.v3-top \.v4-date\[data-short\] \{ display: inline; \}\n\}/);
  });

  it("is two units; the ' · ' is the first thing inside the second one, never a sibling at a line end", () => {
    const { container } = render(<TopLine s={s} onSynced={async () => true} />);
    const p = wide(container);
    expect(Array.from(p.children).map((c) => c.className)).toEqual(["v4-date", "v3-date-b"]);
    const second = p.querySelector(".v3-date-b") as HTMLElement;
    const sep = second.firstElementChild as HTMLElement;
    expect(sep).toHaveClass("v3-date-sep");
    expect(sep).toHaveAttribute("aria-hidden", "true");
    expect(sep.textContent).toBe(" · ");
    expect(p.textContent).toBe(`Dinsdag 8 december · Bijgewerkt ${localTime(s.lastSyncedAt)}`);
  });

  it("the date alone, or the no-Garmin word, keep the same shape; date only has no separator", () => {
    const only = render(<TopLine s={s} onSynced={async () => true} dateOnly />);
    expect(only.container.querySelector(".v3-date-sep")).toBeNull();
    expect(wide(only.container).textContent).toBe("Dinsdag 8 december");
    only.unmount();
    const nog = render(<TopLine s={s} onSynced={async () => true} noGarmin="Zonder Garmin" />);
    expect(nog.container.querySelector(".v3-date-b > .v3-date-sep + .nog-top")).not.toBeNull();
    expect(wide(nog.container).textContent).toBe("Dinsdag 8 december · Zonder Garmin");
  });

  it("the stylesheet draws the separator in the gap before the second unit, clipped when that unit wraps to column 0", () => {
    const status = css("components/status/status.css");
    expect(status).toMatch(/\.v3-date \{[^}]*display: flex; flex-wrap: wrap;[^}]*overflow: clip; overflow-clip-margin: 0px;/);
    expect(status).toMatch(/\.v3-date-b \{[^}]*position: relative/);
    expect(status).toMatch(/\.v3-date-sep \{ position: absolute; right: 100%/);
  });

  it("the '·' is centred in the gap: the separator box is exactly as wide as the gap, at every width (retro 032 overlap)", () => {
    // before: a right-aligned " · " box 1.1em wide in a 0.6em phone gap put the dot on the date's last letter
    const status = css("components/status/status.css");
    expect(status).toMatch(/\.v3-date \{ --date-gap: 1\.1em;[^}]*column-gap: var\(--date-gap\);/);
    expect(status).toMatch(/\.v3-date-sep \{ position: absolute; right: 100%; width: var\(--date-gap\); text-align: center; white-space: nowrap; \}/);
    expect(status).not.toMatch(/\.v3-date-sep \{[^}]*padding/);
    // the phone gap only narrows through the same variable, and not below 0.85em (the dot must clear the 4 px clip edge when wrapped)
    expect(status).toMatch(/\.v3-top \.v3-date \{ font-size: var\(--fs-foot\); --date-gap: 0\.85em; \}/);
    expect(status).not.toMatch(/\.v3-top \.v3-date \{[^}]*column-gap/);
  });
});

// ---------------------------------------------------------------------------------------------------- Kracht (late)

/** /api/strength answers when `release` is called; the other reads of Vandaag answer at once. */
function serveToday(strength: "defer" | "fail" = "defer") {
  let release: (r: Response | Error) => void = () => undefined;
  const pending = new Promise<Response>((res, rej) => {
    release = (r) => (r instanceof Error ? rej(r) : res(r));
  });
  const s = f.morning;
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) => {
      if (path === "/api/strength") return strength === "fail" ? Promise.reject(new Error("down")) : pending;
      const r =
        path === "/api/status" ? json(s) : path === "/api/home" ? json(f.homeFor(s)) : path === "/api/coach/note" ? json({ status: "NONE" }) : path.startsWith("/api/week") ? json(path.includes("?week=") ? nextWeek() : weekResponse()) : path === "/api/weight" ? json(weight()) : path === "/api/food" || path.startsWith("/api/food?") ? json(foodDay()) : json({ code: "NOT_MOCKED" }, 404);
      return Promise.resolve(r);
    }),
  );
  return { release };
}
const doorRows = (c: HTMLElement) => Array.from((c.querySelector("nav.v4-doors") as HTMLElement).children).map((e) => `${e.tagName}:${e.className}:${e.textContent}`);
const settle = () => act(async () => void (await new Promise((r) => setTimeout(r, 20))));

describe("V5-2 Kracht row: a late /api/strength answer never shifts the rows", () => {
  it("no Kracht row: the doors list is identical before and after the read, and no placeholder is ever drawn", async () => {
    const { release } = serveToday();
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await settle();
    const before = doorRows(container);
    expect(container.querySelector(".v4-door-hold")).toBeNull();
    release(json(fixtures.empty));
    await settle();
    expect(doorRows(container)).toEqual(before);
    expect(container.querySelector(".v4-door-hold")).toBeNull();
    expect(screen.queryByRole("link", { name: /Kracht/ })).toBeNull();
  });

  it("a Kracht row known from an earlier read keeps its place: held while loading, replaced in the same slot, the others in their order", async () => {
    const first = serveToday();
    const one = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    first.release(json(fixtures.overview));
    await screen.findByRole("link", { name: /Kracht: 2 voorstellen/ });
    one.unmount();

    const { release } = serveToday();
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await settle();
    const rows = () => Array.from((container.querySelector("nav.v4-doors") as HTMLElement).children);
    const held = rows();
    // BL-265: "Vraag je coach" is the first row, always there; the Kracht hold is the row after it
    expect(held[0]).toHaveAttribute("href", "/coach?focus=composer");
    expect(held[1]).toHaveClass("v4-door-hold");
    expect(held[1]).toHaveAttribute("aria-hidden", "true");
    // R4: the hold has the real door's two-line structure (b + small) so its height matches
    expect(held[1].querySelectorAll("span > b, span > small")).toHaveLength(2);
    // S-D: jsdom lays nothing out (offsetHeight 0), so no height was measured and the hold falls back to the CSS min-height
    expect((held[1] as HTMLElement).style.height).toBe("");
    release(json(fixtures.overview));
    await screen.findByRole("link", { name: /Kracht: 2 voorstellen/ });
    const landed = rows();
    expect(landed).toHaveLength(held.length); // same number of rows: nothing was inserted above the others
    expect(landed[0]).toBe(held[0]); // the first row never moved
    expect(landed[1]).toHaveAttribute("href", "/workouts/strength");
    expect(landed.slice(2).map((e) => e.textContent)).toEqual(held.slice(2).map((e) => e.textContent));
  });

  it("S-D: the hold reserves the real row's last measured height (a two-line preview on a phone)", async () => {
    const spy = vi.spyOn(HTMLElement.prototype, "offsetHeight", "get").mockReturnValue(77);
    try {
      const first = serveToday();
      const one = render(<TodayView />);
      await screen.findByRole("heading", { level: 1 });
      first.release(json(fixtures.overview));
      await screen.findByRole("link", { name: /Kracht: 2 voorstellen/ });
      one.unmount();

      serveToday();
      const { container } = render(<TodayView />);
      await screen.findByRole("heading", { level: 1 });
      await settle();
      expect((container.querySelector(".v4-door-hold") as HTMLElement).style.height).toBe("77px");
    } finally {
      spy.mockRestore();
    }
  });

  it("a hint from an earlier read does not leave a gap when this read finds nothing or fails", async () => {
    const first = serveToday();
    const one = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    first.release(json(fixtures.overview));
    await screen.findByRole("link", { name: /Kracht: 2 voorstellen/ });
    one.unmount();

    const failing = serveToday("fail");
    expect(failing).toBeDefined();
    const { container } = render(<TodayView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(container.querySelector(".v4-door-hold")).toBeNull());
    expect(screen.queryByRole("link", { name: /Kracht/ })).toBeNull();
  });

  it("StrengthLine alone renders nothing while loading when no row was seen before", () => {
    serveToday();
    const { container } = render(<StrengthLine />);
    expect(container).toBeEmptyDOMElement();
  });
});

// --------------------------------------------------------------------------------------------- empty Eten / Gewicht

describe("V5-2 empty Eten page: the band, one Primary, an empty first card", () => {
  const noData = (): Routes => ({ "GET /api/food": fjson(emptyDay({ target: null, remaining: null })) });

  it("renders the food band (tint class, hexagon, word, lede), one Primary 'Eten toevoegen' and the empty frame with 'Nog geen dagdoel.'", async () => {
    pageWidth(390);
    serveRoutes(noData());
    const { container } = render(<FoodView />);
    const lede = await screen.findByRole("heading", { level: 1 });
    expect(lede).toHaveTextContent("Nog niets bijgehouden.");
    const band = container.querySelector(".v5-dband") as HTMLElement;
    expect(band).toHaveClass("m-food");
    expect(band.querySelector(".mk.hx")).not.toBeNull();
    expect(band.querySelector(".v5-dband-eyebrow")?.textContent).toBe("Eten");
    expect(band.contains(lede)).toBe(true);
    const primaries = container.querySelectorAll(".wk-primary");
    expect(primaries).toHaveLength(1);
    expect(primaries[0]).toHaveTextContent("Eten toevoegen");
    expect(band.contains(primaries[0])).toBe(true);
    const frame = screen.getByTestId("empty-frame");
    expect(frame).toHaveTextContent("Nog geen dagdoel.");
    expect(frame.querySelector(".v5-empty-bar")).not.toBeNull();
    expect(container.querySelector(".fd-meter")).toBeNull();
  });

  it("a day with a target is not empty: no band, the normal lede and meter", async () => {
    pageWidth(390);
    serveRoutes({ "GET /api/food": fjson(emptyDay()) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".v5-dband")).toBeNull();
    expect(container.querySelector(".fd-meter")).not.toBeNull();
  });
});

describe("V5-2 empty Gewicht page: the band, one Primary, an empty first card", () => {
  const routes = (w: object): Routes => ({
    "GET /api/weight": fjson(w),
    "GET /api/coach/profile": fjson(profile()),
    "GET /api/food": fjson(foodDay()),
    "GET /api/food/target/history?weeks=8": fjson(history()),
  });

  it("canEnter: the weight band (no eyebrow: the title says Gewicht), a quiet 'Gewicht invoeren' link that focuses the form's field, ONE Primary on the page (Opslaan), and the empty chart frame", async () => {
    pageWidth(390);
    serveRoutes(routes({ ...NO_WEIGHT, canEnter: true }));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 1, name: "Gewicht" });
    const band = await waitFor(() => {
      const b = container.querySelector(".v5-dband") as HTMLElement;
      expect(b).not.toBeNull();
      return b;
    });
    expect(band).toHaveClass("m-weight");
    expect(band.querySelector(".v5-dband-eyebrow")).toBeNull(); // S8: "Gewicht" is said once, by the page title
    expect(band).toHaveTextContent("Nog geen weegmomenten. Voer je gewicht in.");
    expect(band.querySelector(".wk-primary")).toBeNull();
    const primaries = container.querySelectorAll(".wk-primary");
    expect(primaries).toHaveLength(1); // M3: the form's Opslaan is the single Primary
    expect(primaries[0]).toHaveTextContent("Opslaan");
    const primary = band.querySelector(".wk-link") as HTMLElement;
    expect(primary).toHaveTextContent("Gewicht invoeren");
    await userEvent.click(primary);
    expect(screen.getByLabelText("Gewicht in kg")).toHaveFocus();
    const frame = screen.getByTestId("empty-frame");
    expect(frame.querySelector("svg.v5-empty-axes")).not.toBeNull();
    expect(frame).toHaveTextContent("Nog te weinig weegmomenten voor een trend.");
  });

  it("with a Garmin and no weigh-in there is no Primary (nothing can be entered here): the band and the frame stay", async () => {
    pageWidth(390);
    serveRoutes(routes(NO_WEIGHT));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 1, name: "Gewicht" });
    await waitFor(() => expect(container.querySelector(".v5-dband")).not.toBeNull());
    expect(container.querySelector(".v5-dband")).toHaveTextContent("Nog geen weegmomenten in Garmin Connect.");
    expect(container.querySelector(".wk-primary")).toBeNull();
    expect(screen.getByTestId("empty-frame")).toBeInTheDocument();
  });

  it("with weigh-ins there is no band", async () => {
    pageWidth(390);
    serveRoutes(routes(weight()));
    const { container } = render(<WeightView />);
    await screen.findByRole("heading", { level: 1, name: "Gewicht" });
    await act(async () => void (await new Promise((r) => setTimeout(r, 30))));
    expect(container.querySelector(".v5-dband")).toBeNull();
  });
});

// ------------------------------------------------------------------------------------------------- F3 fix round

describe("F3 fix round: CSS pins", () => {
  const status = css("components/status/status.css");
  const food = css("components/food/food.css");
  const chat = css("components/chat/chat.css");

  it("M1: the hero eyebrow wraps so 'Gereedheid N' drops below the day word instead of overflowing", () => {
    expect(status).toMatch(/\.v3-eyebrow \{[^}]*flex-wrap: wrap; row-gap: 0;/);
  });

  it("M2: the Presteren 'Per dag' label has an explicit edge above the bars, clear of the caption", () => {
    expect(status).toMatch(/\.v4-chart-gap \{ margin-top: 28px; \}/);
    expect(status).toMatch(/\.v4-chart-gap > \.v4-band-lab \{ top: -18px; \}/);
  });

  it("M3: wide, the band and the empty frame are the content column, not the whole main box", () => {
    expect(food).toMatch(/@media \(min-width: 900px\) \{[^@]*\.v5-dband \{ margin-inline: 0; padding-inline: var\(--sp-4\); border-radius: var\(--r-panel\); max-width: 40rem; \}[^@]*\.v5-empty-frame \{ max-width: 40rem; \}/);
  });

  it("M4 + S7: the domain switcher uses a type role (it scales at large text), keeps its labels whole and tightens under 360 px", () => {
    expect(status).toMatch(/\.v4-switcher > a \{ padding: 0 12px; font-size: var\(--fs-foot\); min-width: max-content; \}/);
    expect(status).not.toMatch(/\.v4-switcher > a \{[^}]*0\.875rem/);
    expect(status).toMatch(/@media \(max-width: 359\.98px\) \{ \.v4-switcher > a \{ padding: 0 8px; \} \}/);
  });

  it("S1: the top line's second unit and sync control wrap at large text; the clip row has room for a focus ring", () => {
    expect(status).toMatch(/\.v3-date-b \{[^}]*flex-wrap: wrap;/);
    // the label wraps inside its own box and the glyph stays beside it (it used to drop to a line of its own at 360 px)
    expect(status).toMatch(/\.v3-date \.v4-sync \{ white-space: normal; text-align: start; min-width: 0; \}/);
    expect(status).toMatch(/\.v3-date \.v4-sync > span \{ min-width: 0; \}/);
    // S-A: the clip edge sits 4 px out (where the sync button's hover pill starts) and that button's focus ring is drawn
    // inset, so the ring stays whole at the row's edge while a wrapped unit's "·" (at -gap/2) is clipped
    expect(status).toMatch(/\.v3-date \{[^}]*overflow: clip; overflow-clip-margin: 0px; padding-inline: 4px; margin-inline: -4px;/);
    expect(status).toMatch(/\.v3-date \.v4-sync:focus-visible \{ outline-offset: -2px; \}/);
    expect(status).toMatch(/\.v4-sync \{[^}]*padding: 0 4px; margin: 0 0 0 -4px;/);
    expect(status).not.toMatch(/\.v3-date \{[^}]*overflow-x: clip/);
  });

  it("M-A: the intrinsic-width switcher wraps to a second row instead of overflowing at large text", () => {
    expect(status).toMatch(/\.v4-switcher \{[^}]*flex-wrap: wrap;/);
  });

  it("S-B: a link-styled button in a domain band resets the global button fill", () => {
    expect(food).toMatch(/\.v5-dband button\.wk-link \{[^}]*background: transparent; padding: 0; border-radius: 0; min-height: var\(--tap-min\);/);
  });

  it("S2, S3, S5: proposal card spacing, no hairline under the Bij jou gezien title, the wide check-in padding", () => {
    expect(status).toMatch(/\.v3-la \.wk-prop \{ margin: 0; padding-bottom: var\(--sp-1\); \}/);
    expect(status).toMatch(/\.v4-seen\.v5-card \.v4-seen-body \{ border-top: 0; padding-top: 4px; \}/);
    expect(status).toMatch(/@media \(min-width: 900px\) \{[^@]*\.v4-check \{ padding: 16px 16px 8px; \}/);
  });

  it("S6: the empty Eten Primary hugs its label", () => {
    expect(food).toMatch(/\.v5-dband \.fd-addbtn \{ display: inline-flex; width: auto; margin: 4px 0 0; \}/);
  });

  it("S9: the coach-off list has disc markers in ink3 and its Primary a top margin", () => {
    expect(chat).toMatch(/\.ch-off-list \{[^}]*list-style: disc;/);
    expect(chat).toMatch(/\.ch-off-list li::marker \{ color: var\(--ink3\); \}/);
    expect(chat).toMatch(/\.ch-off-list \+ \.wk-primary \{ margin-top: var\(--sp-2\); \}/);
  });
});

describe("F3 fix round: structure", () => {
  it("S4/S-C: one caption per band: no 'je normaal' label next to the axis words; 'gem. ...' sits inside the strip", () => {
    const { container } = render(<SeenCard effect={f.morning.effectOfTheDay} />);
    const strip = container.querySelector(".v4-strip") as HTMLElement;
    const mean = container.querySelector(".v4-strip-meanlab") as HTMLElement;
    expect(strip.contains(mean)).toBe(true);
    expect(container.querySelector(".v4-strip-lab")).toBeNull();
    expect(container.querySelector(".v4-strip-normrow")).toBeNull();
    expect((strip.nextElementSibling as HTMLElement).className).toBe("v3-dots-words");
  });

  it("S10: two tiles show one numeral size, the smaller step-down of the pair (never below 70 %)", () => {
    expect(sharedScale([])).toBeNull();
    expect(sharedScale([1, 0.84])).toBe(0.84);
    expect(sharedScale([0.76, 0.92])).toBe(0.76);
    expect(sharedScale([0.5])).toBe(TILE_FLOOR);
  });

  it("S10: the rendered pair share the narrower tile's scale", () => {
    // the first value needs 0.84, the second fits at 1; both must end at 0.84
    Object.defineProperty(HTMLElement.prototype, "scrollWidth", {
      configurable: true,
      get(this: HTMLElement) {
        const long = this.textContent === "1.240 kcal";
        return long && Number(this.style.getPropertyValue("--tile-scale") || 1) > 0.84 ? 200 : 100;
      },
    });
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get: () => 150 });
    const rows = [
      { term: "Eten", rich: [{ ib: "1.240 kcal" }], domain: "food" as const },
      { term: "Gewicht", rich: [{ b: "84,2 kg" }], domain: "weight" as const },
    ];
    const { container } = render(<Fits rows={rows} className="v5-tiles" tile />);
    const scales = Array.from(container.querySelectorAll(".v5-tile-big")).map((e) => e.getAttribute("data-scale"));
    expect(scales).toEqual(["0.84", "0.84"]);
  });

  it("M3: the empty Eten page has one Primary and it sits with the Foto row inside the band", async () => {
    pageWidth(390);
    serveRoutes({ "GET /api/food": fjson(emptyDay({ target: null, remaining: null })) });
    const { container } = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelectorAll(".wk-primary")).toHaveLength(1);
    expect(container.querySelector(".v5-dband .fd-addrow .wk-primary")).not.toBeNull();
    expect(container.querySelectorAll(".fd-addrow")).toHaveLength(1);
  });
});
