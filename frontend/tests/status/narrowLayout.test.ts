// #74 and #75 at 200 px / 320 px: jsdom does no layout, so the rules that stop the overflow are pinned in the CSS text
// (measured in a browser: Vandaag at 200 px scrollWidth 200, no overlap).
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

const css = (rel: string) => readFileSync(join(__dirname, "../..", rel), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
const rule = (text: string, selector: string) => {
  const i = text.indexOf(`${selector} {`);
  expect(i, `${selector} exists`).toBeGreaterThanOrEqual(0);
  return text.slice(i, text.indexOf("}", i));
};
/** Every rule of a file under the app's step for "a phone with a much bigger text". */
const phoneBigText = (rel: string) => [...css(rel).matchAll(/@media \(max-width: 18rem\) \{((?:[^{}]*\{[^{}]*\})*)\s*\}/g)].map((m) => m[1]).join("\n");

describe("narrow layout rules", () => {
  const status = css("components/status/status.css");
  it("#74: the day word may wrap inside its eyebrow", () => {
    const r = rule(status, ".v3-verdict .v3-day");
    expect(r).not.toMatch(/white-space:\s*nowrap/);
    expect(r).toMatch(/max-width:\s*100%/);
  });
  it("#74: the check-in card can shrink below its content", () => {
    expect(rule(status, ".v4-check")).toMatch(/min-width:\s*0/);
  });
  // Measured in a browser at 100, 125, 130, 150 and 200 % text, 200 to 1440 px, with the longest answer chosen: no word outside its box.
  it("#311 and #74: a track without room for its words puts them one under the other, whatever made it too narrow", () => {
    const ui = css("app/ui.css");
    expect(rule(ui, ".ui-track")).toMatch(/container: track \/ inline-size;[^}]*flex-wrap: wrap/);
    expect(rule(ui, ".ui-track > button")).toMatch(/min-width: min-content/); // the net: a word that does not fit goes to the next row
    expect(ui).toMatch(/@container track \(max-width: 15rem\) \{\s*\.ui-track:not\(\.ng-track-stack, \.ng-track-grid, \.ng-track-row\) > button \{ flex: 1 0 100%; min-height: var\(--tap-min\); \}/);
    // the check-in's tick stands above the word only while the words share a row
    expect(status).toMatch(/@container track \(max-width: 15rem\) \{[^@]*\.ui-track\.ui-track > button svg \{ position: static;/);
  });
  it("#311: the Week page's track keeps its own columns and still stacks", () => {
    const week = css("components/week/week.css");
    expect(rule(week, ".wk-track .ui-track > button")).not.toMatch(/min-width/);
    expect(week).toMatch(/@container track \(max-width: 16rem\) \{\s*\.wk-track \.ui-track > button \{ flex-basis: 100%; min-height: var\(--tap-min\); \}/);
  });
  it("#311: the nine kinds of the workout form ask their own track: three, two or one a row, never a word over the next", () => {
    const forms = css("components/nogarmin/nogarmin.css");
    expect(forms).toMatch(/\.ng-track-grid \{ display: grid; grid-template-columns: repeat\(6, minmax\(0, 1fr\)\); \}/);
    expect(forms).toMatch(/\n\.ng-track-grid > button \{ grid-column: span 2; min-width: 0;/); // min-content pushed the chosen kind out of the track
    expect(forms).toMatch(/@container track \(max-width: 23rem\) \{\s*html\[data-display="large"\] \.ng-track-grid > button \{ grid-column: span 3; \}/);
    expect(forms).toMatch(/@container track \(max-width: 20rem\) \{\s*\.ng-track-grid[^{]*> button:nth-child\(n\) \{ grid-column: 1 \/ -1; \}/);
    expect(forms).not.toMatch(/last-child:nth-child\(odd\)/); // #320: a lone "Anders" is as wide as the others, never the whole row
    // #320: "Hoe zwaar was het?" goes one a row at the same step, and both lists stand on the leading edge
    expect(forms).toMatch(/@container track \(max-width: 20rem\) \{[^@]*\.ng-track-row > button \{ flex: 1 0 100%; \}/);
    expect(forms).toMatch(/@container track \(max-width: 20rem\) \{[^@]*:is\(\.ng-track-grid, \.ng-track-row\) > button \{[^}]*justify-content: flex-start; text-align: left;/);
    expect(forms).not.toMatch(/@media \(max-width: 359px\)/); // a media query cannot see the text size
    expect(rule(forms, ".ng-row2")).toMatch(/repeat\(auto-fit, /); // date and minutes: one row at 360, else under each other
  });
  it("#311: the spots link goes under the check-in's line when the line has less than 6 em beside it", () => {
    expect(rule(status, ".v5-feel-foot")).toMatch(/flex-wrap: wrap/);
    expect(rule(status, ".v5-feel-st")).toMatch(/flex: 1 1 6em/);
  });
  it("#311: Weergave's choices stack and a language name stays inside its half", () => {
    expect(css("components/energy/energy.css")).toMatch(/@container display \(max-width: 15rem\) \{\s*\.es-display \.es-seg \{ grid-auto-flow: row; \}/);
    expect(rule(css("app/settings/settings.css"), ".st-main .ui-seg > div > span")).toMatch(/min-width: min-content/);
  });
  // Measured in a browser at 200 % text on 27 pages: 360 px wide (nine pages were 410 to 478 wide) and no words on each other.
  it("#318: at a much bigger text the five tab words share the bar and stay inside it", () => {
    const ui = css("app/ui.css");
    expect(ui).toMatch(/@media \(max-width: 43\.749rem\) \{ \.ui-tabs a \{ font-size: min\(var\(--fs-tab\), 4\.75vw\); \} \}/);
    expect(ui).toMatch(/@media \(max-width: 380px\) \{ \.ui-tabs a \{ font-size: min\(var\(--fs-tab\) \* 0\.909, 4\.75vw\); \} \}/);
    expect(phoneBigText("app/ui.css")).toMatch(/\.ui-tabs li \{ flex: 1 1 auto; \}/);
  });
  it.each([
    ["app/ui.css", ".ui-list"],
    ["components/v2/v2.css", ".day-receipt-top"],
    ["components/auth/auth.css", ".auth-card"],
    ["components/auth/auth.css", ".auth-field"],
    ["components/settings/own-data.css", ".od-form"],
  ])("#318: %s %s never gets wider than its page by what stands in it", (file, selector) => {
    expect(rule(css(file), `\n${selector}`)).toMatch(/grid-template-columns: minmax\(0, 1fr\)/);
  });
  it.each([
    ["components/dashboard/metrics.css", ".ui-list > .mrow-plain, .mrow > details > summary", /minmax\(0, 1fr\) auto/],
    ["components/dashboard/metrics.css", ".mrow > details > summary .mrow-value", /grid-column: 1; margin-left: 0; text-align: left/],
    ["components/food/food.css", ".ft-door", /flex-direction: column; align-items: flex-start/],
    ["components/week/week.css", ".wk-pastn, .wk-pasts", /grid-column: 1/],
    ["components/dashboard/day.css", ".scoringList li", /minmax\(0, 1fr\)/],
    ["components/status/status.css", ".v3-kv", /minmax\(0, 1fr\)/],
    ["components/status/status.css", ".v3-row", /"lab lab" "val val"/],
    ["components/journal/journal.css", ".v2-freq li", /minmax\(0, 1fr\)/],
    ["components/home/home.css", ".ui-spot", /flex-wrap: wrap/],
    ["components/energy/day.css", ".ed-row", /minmax\(0, 1fr\)/],
    ["components/food/food.css", ".fd-door", /minmax\(0, 1fr\) calc\(18 \* var\(--gl\)\)/],
    ["components/body/body-map.css", ".bm-list-name", /flex: 1 0 100%/],
    ["components/week/week.css", ".wk-weight-top", /flex-wrap: wrap/],
    ["components/body/body-map.css", ".bm-figures", /minmax\(0, 1fr\)/], // #210: front and back under each other
    ["components/body/body-map.css", ".bm-choice", /minmax\(0, 1fr\)/], // three words beside each other made the page wider
    ["components/settings/coach-settings.css", ".ls-feed", /minmax\(0, 1fr\)/],
    ["components/workouts/workout-detail.css", ".ui-zones .ui-track", /grid-row: 2/],
  ])("#318: on a phone with a much bigger text %s puts the value of %s under its name", (file, selector, layout) => {
    expect(rule(phoneBigText(file), selector)).toMatch(layout);
  });
  it.each([
    ["app/ui.css", ".ui-band-in", /"label label" "scale scale" "val word"/],
    ["components/v2/v2.css", ".day-score", /flex-wrap: wrap/],
    ["components/v2/v2.css", ".v2-xc-band", /display: none/],
    ["components/insights/insights.css", ".wk-stat", /flex-wrap: wrap/],
    ["components/insights/insights.css", ".wk-item > .ui-row-d > summary::after", /grid-column: 2; grid-row: 1/],
    // the name of a past day was gone behind its ellipsis (WCAG 1.4.4)
    ["components/week/week.css", ".wk-title, .wk-pastn", /overflow: visible; overflow-wrap: anywhere/],
    // the names of the log stood in pieces ("Ha / ver / mo / ut"), the page's name was cut to "Ete"
    ["components/food/food.css", ".fd-ename", /grid-column: 1 \/ -1/],
    ["components/food/food.css", ".fd-planned", /grid-template-columns: minmax\(0, 1fr\);/],
    ["components/food/food.css", ".fd-top", /flex-wrap: wrap/],
    ["components/workouts/workout-detail.css", ".hrZoneLabels", /grid-column: 1 \/ -1; grid-row: 3/],
    ["components/energy/day.css", ".ed-mrow", /minmax\(0, 1fr\) calc\(22 \* var\(--gl\)\)/],
    ["components/energy/day.css", ".ed-axis span:nth-child(2)", /display: none/],
  ])("#318: on a phone with a much bigger text %s gives %s the room its words need", (file, selector, layout) => {
    expect(rule(phoneBigText(file), selector)).toMatch(layout);
  });
  it("#318: the healing chart and the readiness bar go by their own width, so a column of a wide page counts too", () => {
    const container = (size: string) => status.match(new RegExp(`@container \\(max-width: ${size}\\) \\{((?:[^{}]*\\{[^{}]*\\})*)\\s*\\}`))?.[1] ?? "";
    // em of the chart's own words, so "Grote letters" (which leaves rem as it is) counts as well
    expect(rule(status, ".v3-curve-box")).toMatch(/container-type: inline-size; font-size: var\(--fs-chart\)/);
    expect(rule(container("25em"), ".v3-curve-tag")).toMatch(/display: none/);
    expect(rule(container("25em"), ".v3-curve-key")).toMatch(/display: flex/);
    expect(rule(container("25em"),".v3-curve-x[data-between]")).toMatch(/display: none/);
    expect(rule(status, ".v3-sum")).toMatch(/padding: 16px/);
    expect(status).toMatch(/\.v3-sum \{ container-type: inline-size; \}/);
    expect(rule(container("16rem"), ".v3-thr > span")).toMatch(/grid-column: 1 \/ -1/);
  });
  it("#318: on Eten the add panel and the right column of the goal go by their own width too", () => {
    const food = css("components/food/food.css");
    const container = (size: string) => [...food.matchAll(new RegExp(`@container \\(max-width: ${size}\\) \\{((?:[^{}]*\\{[^{}]*\\})*)\\s*\\}`, "g"))].map((m) => m[1]).join("\n");
    expect(rule(food, "\n.fa-panel")).toMatch(/container-type: inline-size/);
    expect(rule(container("15rem"), ".fd-planned")).toMatch(/grid-template-columns: minmax\(0, 1fr\);/);
    expect(rule(food, "\n.ft-right")).toMatch(/container-type: inline-size/);
    expect(rule(container("18rem"), ".ft-door")).toMatch(/flex-direction: column/);
  });
  it("the state of 'Tweede stap' has its quiet style in a file Instellingen loads", () => {
    expect(rule(css("components/auth/auth.css"), ".sf-rowvalue")).toMatch(/color: var\(--ink2\); font-weight: 400/);
  });
  it("#318: what stands between words grows with them, and a table scrolls inside its own box", () => {
    const v2 = css("components/v2/v2.css");
    expect(rule(v2, ".v2-es-plot")).toMatch(/height: 4rem/);
    expect(rule(v2, ".v2-es-band")).toMatch(/top: 1\.5rem/);
    expect(rule(v2, ".v2-xc-plot")).toMatch(/margin-right: calc\(6px \+ 1\.5rem\)/);
    expect(rule(css("components/status/status.css"), ".v4-srow")).toMatch(/max\(44px, 2\.25rem\)/);
    expect(rule(css("components/workouts/workout-detail.css"), ".wd-tablebox")).toMatch(/overflow-x: auto/);
  });
  it("#318: Dagen's sync line goes under the date from 118 % text on a phone of 360", () => {
    const day = css("components/dashboard/day.css");
    expect(day).toMatch(/@media \(max-width: 19\.9rem\) \{\s*\.dp \{ flex-wrap: wrap; row-gap: 0; \}[^@]*\.dp-meta \.syncLine \{ text-align: left; \}/);
  });
  it("Wat werkt's little track does not restyle Week's answer row, which has the same class", () => {
    expect(css("components/insights/insights.css")).not.toMatch(/(^|[},]\s*)\.wk-track/m);
  });
  it("#75: the sync-off note breaks long words", () => {
    expect(rule(css("app/settings/settings.css"), ".settingsNote")).toMatch(/overflow-wrap:\s*anywhere/);
  });
  it("#75: the strip sub line breaks long words", () => {
    expect(rule(css("components/onboarding/strip.css"), ".ob-strip-sub")).toMatch(/overflow-wrap:\s*anywhere/);
  });
  it("#75: the onboarding line breaks long words", () => {
    expect(rule(css("components/onboarding/onboarding.css"), ".ob-line")).toMatch(/overflow-wrap:\s*anywhere/);
  });
  it("#75: the fetch note breaks long words", () => {
    expect(rule(status, ".v3-fetch-note")).toMatch(/overflow-wrap:\s*anywhere/);
  });
});

// Design review of the P1 batch, measured in a browser at 360 px.
describe("placement and reach", () => {
  it("the strip's verb starts on its sentence's edge: three classes, so week.css's shell padding never wins on load order", () => {
    expect(rule(css("components/onboarding/strip.css"), ".ob-strip .wk-textbtn.ob-plain")).toMatch(/padding-left:\s*0/);
  });
  it("a Veiligheid guide link is a full tap target without taking more room", () => {
    const security = css("components/settings/security.css");
    expect(rule(security, ".sec-guide")).toMatch(/--sec-reach:\s*calc\(\(var\(--tap-min\) - 1\.45em\) \/ 2\)/);
    expect(rule(security, ".sec-guide a")).toMatch(/padding-block:\s*var\(--sec-reach\); margin-block:\s*calc\(-1 \* var\(--sec-reach\)\)/);
  });
  it("#223: 'Hou het plan' wraps whole under 'Pas het plan aan' and its words start at the card's text", () => {
    const week = css("components/week/week.css");
    // what the button gives up at its start, the gap beside the first button gives back
    expect(rule(week, ".ui-shell .wk-textbtn")).toMatch(/padding: 0 var\(--sp-2\)/);
    expect(rule(week, ".wk-prop-actions .wk-textbtn")).toMatch(/margin-inline-start: calc\(-1 \* var\(--sp-2\)\)/);
    expect(rule(week, ".wk-prop-actions")).toMatch(/gap: var\(--sp-2\) calc\(var\(--sp-5\) \+ var\(--sp-2\)\);[^}]*flex-wrap: wrap/);
  });
  // Measured in a browser at 200 % text, 320, 360 and 393 px: 33 states of Vandaag and the pages of #321, no word outside its card.
  it.each([
    ["components/status/status.css", ".v3-verdict h1", /font-size: min\(var\(--fs-verdict\), 16vw\); overflow-wrap: anywhere; hyphens: auto/],
    ["components/status/status.css", ".v3-qs-done", /flex-wrap: wrap/],
    ["components/status/status.css", ".v3-qs-done > span:not(.v3-ok)", /flex: 1 1 calc\(100% - 20 \* var\(--gl\) - 10px\); min-width: 0/],
    ["components/status/status.css", ".v5-feel-spots", /flex: 0 1 auto; white-space: normal/],
    ["components/status/status.css", ".v5-why .v3-fits", /grid-template-columns: minmax\(0, 1fr\)/],
    ["components/week/week.css", ".wk-plan", /grid-template-columns: minmax\(0, 1fr\)/],
    // the time stands above the title and every line of a day starts at one edge, with the whole width
    ["components/week/week.css", ".wk-wbtn", /grid-template-columns: minmax\(0, 1fr\) auto/],
    ["components/week/week.css", ".wk-time, .wk-line", /grid-column: 1 \/ -1/],
    ["components/week/week.css", ".wk-meal, .wk-restday", /padding-left: 0/],
    ["components/week/week.css", ".wk-page .wk-call, .wk-annot", /margin-left: 0/],
    // what stood beside a text in a column of one word goes under it
    ["app/ui.css", ".ui-sec-h > .ui-foot", /flex-basis: 100%/],
    ["components/status/status.css", ".v3-row-nt", /flex-direction: column/],
    ["components/status/status.css", ".v5-feel .v4-q-h", /display: grid; grid-template-columns: calc\(12 \* var\(--gl\)\) minmax\(0, 1fr\)/],
    // a mark stands beside the first line of its words, and grows with them
    ["components/week/week.css", ".wk-line > .v3-stair", /margin-top: calc\(\(1\.4em - 11 \* var\(--gl\)\) \/ 2\)/],
    ["components/status/status.css", ":is(.v3-row-lab, .v3-sechead h2, .v3-kv dt) > :is(.mk, .sev)", /margin-block: 0\.7em -0\.7em; translate: 0 -50%/],
    // the word of a band taller than the band is the key above the chart, never across the line
    ["components/status/status.css", ".v4-chart-box > .v4-band-key", /top: auto !important; bottom: calc\(100% \+ 6px\)/],
    ["components/week/week.css", ".wk-bar .wk-barrow", /flex-direction: column; align-items: stretch/],
    ["components/nogarmin/nogarmin.css", ".ng-wtable .ng-rowtxt > b", /grid-column: 1 \/ 3/],
    // a long word gets the browser's hyphen instead of a loose last letter ("Intensiteitsminute / n") or a cut end
    ["components/status/status.css", ".v3-kv dt", /hyphens: auto/],
    ["components/status/status.css", ".v5-why .v3-because", /overflow-wrap: anywhere; hyphens: auto; hyphenate-limit-chars: 14/], // #344
    ["components/status/status.css", ".v3-top .v4-date", /white-space: normal/], // #344
    ["app/ui.css", ".ui-band-label", /overflow-wrap: anywhere; hyphens: auto/],
    ["components/settings/own-data.css", ".od-text", /hyphens: auto/],
  ])("#321: on a phone with a much bigger text, %s %s keeps its words inside", (file, selector, layout) => {
    expect(rule(phoneBigText(file), selector)).toMatch(layout);
  });
  it("#321: on a 320 px phone the status of a past day stands under its name, which keeps its last word", () => {
    const week = css("components/week/week.css");
    const narrow = /@media \(max-width: 22rem\) \{((?:[^{}]*\{[^{}]*\})*)\s*\}/.exec(week)?.[1] ?? "";
    expect(rule(narrow, ".wk-pastrow")).toMatch(/grid-template-columns: 5\.25rem minmax\(0, 1fr\) 1\.25rem/);
    expect(rule(narrow, ".wk-pasts")).toMatch(/grid-column: 2; grid-row: 2/);
    // the bigger-text block comes after it and puts the row back into one column
    expect(week.indexOf("@media (max-width: 22rem)")).toBeLessThan(week.indexOf(".wk-pasts { grid-row: auto; }"));
  });
  it("a training row of Dagen keeps room above and below its two lines", () => {
    expect(rule(css("components/dashboard/day.css"), ".dayWorkout")).toMatch(/padding-block:\s*var\(--sp-2\)/);
  });
});
