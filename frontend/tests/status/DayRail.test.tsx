import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { DayRail } from "@/components/status/Glyphs";
import type { SpotDay } from "@/lib/api";

// GitHub #282: the usual days stand under a bracket with its words above it, as in the app (DayRailBracket), not on a grey block

const day = (n: number): SpotDay => ({ date: `2026-12-${String(n).padStart(2, "0")}`, severity: "MILD", answer: null });

function rail(days: number, usual: { low: number; high: number }) {
  render(
    <DayRail
      days={Array.from({ length: days }, (_, i) => day(i + 1))}
      usual={usual}
      answered={null}
      label="Dag 3, meestal weg na 4 tot 6 dagen"
      usualWord="meestal weg"
      dayWord="dag 3"
    />,
  );
  const el = screen.getByRole("img", { name: "Dag 3, meestal weg na 4 tot 6 dagen" });
  return { el, bracket: el.querySelector(".v4-rail-bracket")?.getAttribute("d"), words: el.querySelector<HTMLElement>(".v4-rail-usual") };
}

test("the bracket runs from the first usual day to the last and the words end at its right end", () => {
  const { el, bracket, words } = rail(3, { low: 4, high: 6 });
  // cells of 16: day 4 starts at 48 and day 6 ends at 96, the bracket stands 2 inside both
  expect(bracket).toBe("M50.5 5V0.5H93.5V5");
  expect(words?.style.width).toBe("94px");
  expect(words?.textContent).toBe("meestal weg");
  expect(el.querySelector("rect")).toBeNull();
});

test("a single usual day keeps its own bracket", () => {
  expect(rail(2, { low: 3, high: 3 }).bracket).toBe("M34.5 5V0.5H45.5V5");
});

test("the dots stand under the bracket on the rail line", () => {
  const { el } = rail(3, { low: 4, high: 6 });
  expect(el.querySelector("line")?.getAttribute("y1")).toBe("15");
});
