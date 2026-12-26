import { readFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { endGutter } from "@/components/status/Minis";
import { SIDEBAR_QUERY } from "@/components/ui/useSidebar";
import { nb } from "@/lib/food";
import { keepRanges, spokenRange, wholeRange } from "@/lib/rangeText";

const N = String.fromCharCode(0xa0); // no-break space
const J = String.fromCharCode(0x2060); // word joiner: no line ends behind the dash
const css = (rel: string) => readFileSync(join(__dirname, "..", rel), "utf8");

describe("a range stays on one line (#319)", () => {
  it("a whole range keeps its spaces and its dash together", () => {
    expect(wholeRange("30 nov – 6 dec")).toBe(`30${N}nov${N}–${J}${N}6${N}dec`);
    expect(wholeRange("52–71")).toBe(`52–${J}71`);
  });
  it("in a longer text only the number ranges are kept whole", () => {
    expect(keepRanges("bij jou meestal 5–6 dagen")).toBe(`bij jou meestal 5–${J}6 dagen`);
    expect(keepRanges("06:30 – 21:30 en later")).toBe(`06:30${N}–${J}${N}21:30 en later`);
    expect(keepRanges("rust – of toch niet")).toBe("rust – of toch niet");
  });
  it("a spoken name has no joiner", () => {
    expect(spokenRange(nb("Ei 2–3 stuks toevoegen"))).toBe("Ei 2–3 stuks toevoegen");
  });
  it("a tick stays with its word", () => {
    expect(nb("✓ gedaan")).toBe(`✓${N}gedaan`);
  });
});

describe("the small spots at a much bigger text (#319)", () => {
  const bigText = (rel: string) => [...css(rel).matchAll(/@media \(max-width: 18rem\) \{((?:[^{}]*\{[^{}]*\})*)\s*\}/g)].map((m) => m[1]).join("\n");
  it("the facts on Instellingen stand under their names so no word breaks", () => {
    expect(bigText("app/settings/settings.css")).toMatch(/\.settingsFacts \{[^}]*grid-template-columns: minmax\(0, 1fr\)/);
  });
  it("a feed's text button starts where the feed's name starts", () => {
    expect(bigText("components/settings/coach-settings.css")).toMatch(/\.ls-feed > \.wk-textbtn \{[^}]*margin-left: calc\(-1 \* var\(--sp-2\)\)/);
  });
  it("a page title and a heading with a value never make a 320 px page wider than the phone", () => {
    expect(css("app/ui.css")).toMatch(/@media \(max-width: 18rem\) \{ \.ui-head h1 \{ font-size: min\(var\(--fs-large-title\), 16vw\); \} \}/);
    expect(bigText("components/status/status.css")).toMatch(/\.v3-sechead \{ flex-wrap: wrap; \}/);
    expect(bigText("components/food/food.css")).toMatch(/\.fd-slothead h2 \{ flex-wrap: wrap;/);
  });
  it.each([
    ["components/food/food.css", ".ft-row", /grid-template-columns: minmax\(0, 1fr\);/],
    ["components/strength/strength.css", ".kr-row-top", /grid-column: 1; grid-row: 2; text-align: left/],
    ["components/status/status.css", ".v4-ev[data-unmarked] .v4-evr", /"n" "p" "t" "d"/],
    ["components/status/status.css", ".v4-srow", /"name name name" "dir dir dir" "then track now"/],
    ["components/settings/coach-settings.css", ".st-row.st-link:has(> .st-val)", /flex-direction: column; align-items: flex-start/],
    ["components/status/status.css", ".v3-days .v3-r", /grid-column: 1; grid-row: 2/],
    ["components/strength/strength.css", ".kr-advice-actions > button", /flex: none/],
    ["app/settings/settings.css", ".st-lang > div", /grid-auto-flow: row/],
    ["components/settings/users.css", ".ui-shell button.usr-del", /margin-left: 0/],
    ["components/coach/coach.css", ".wh-thumb", /grid-column: 1 \/ -1/],
  ])("%s puts what stands beside the name of %s under or above it", (rel, selector, layout) => {
    expect(bigText(rel).split(`\n  ${selector} {`)[1]?.split("}")[0]).toMatch(layout);
  });
  it("the words of a scale wrap and the dates of a user card get the whole card", () => {
    expect(css("components/v2/v2.css")).toMatch(/@container es \(max-width: 14rem\) \{\s*\.v2-es-normal \{[^}]*white-space: normal[^}]*\}\s*@container esband \(max-width: 2\.75rem\) \{ \.v2-es-normal \{ display: none; \} \}/);
    expect(css("components/settings/users.css")).toMatch(/@container \(max-width: 14rem\) \{\s*\.usr-row \{ grid-template-columns: minmax\(0, 1fr\); \}/);
  });
});

describe("the room for a chart's end label (#319)", () => {
  afterEach(() => {
    document.documentElement.style.fontSize = "";
  });
  it.each([
    ["16px", 46],
    ["32px", 82],
  ])("at a text size of %s the label gets %i px", (fontSize, room) => {
    document.documentElement.style.fontSize = fontSize;
    expect(endGutter(46)).toBe(room);
  });
});

describe("the step to the sidebar follows the browser's text (#314)", () => {
  it("the script asks the same question as the stylesheet", () => {
    expect(css("app/ui.css")).toContain(`@media ${SIDEBAR_QUERY} {`);
  });
  it("the columns of Vandaag and Coach grow with the text so they stay full above the tab bar", () => {
    expect(css("components/status/status.css")).toMatch(/\.v5-stack \{ max-width: max\(720px, 45rem\); \}/);
    expect(css("components/chat/chat.css")).toMatch(/\.ch-root \{[^}]*max-width: max\(720px, 45rem\); \}/);
  });
  it.each(["app/ui.css", "components/status/status.css", "components/week/week.css", "components/chat/chat.css", "components/energy/energy.css", "components/energy/batteries.css", "components/energy/day.css", "components/nogarmin/nogarmin.css", "components/onboarding/onboarding.css"])(
    "%s has no step in px left at the sidebar",
    (rel) => {
      expect(css(rel)).not.toMatch(/@media[^{]*(min-width: 700px|max-width: 699)/);
    },
  );
});
