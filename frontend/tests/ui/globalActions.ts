import { expect } from "vitest";

/**
 * ADR 0028 item 7: a tab root's header carries the app's two global actions exactly once, in the app's order:
 * `+` (Eten toevoegen, today's add flow) then Instellingen. Dutch words; the page must be rendered in "nl".
 * (From 700 px CSS hides the round Instellingen button and the sidebar's one stays; jsdom has no layout, so
 * tests/layout.test.ts pins that rule.)
 */
export function expectGlobalActions() {
  const groups = document.querySelectorAll(".ui-actions");
  expect(groups).toHaveLength(1);
  const links = Array.from(groups[0].querySelectorAll("a"));
  expect(links.map((a) => [a.getAttribute("aria-label"), a.getAttribute("href")])).toEqual([
    ["Eten toevoegen", "/food/add"],
    ["Instellingen", "/settings"],
  ]);
  // exactly one Instellingen link on the whole page
  expect(Array.from(document.querySelectorAll("a")).filter((a) => a.getAttribute("href") === "/settings" && a.getAttribute("aria-label") === "Instellingen")).toHaveLength(1);
}
