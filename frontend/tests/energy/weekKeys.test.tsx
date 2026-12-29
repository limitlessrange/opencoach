// React warns about a missing key once per file, so this is its own file: the page without a chart (no Garmin, three filled-in days) is the one
// that draws the weekday heads in a Fragment, and that Fragment needs its key.
process.env.TZ = "Europe/Amsterdam";

import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { EnergyWeekView } from "@/components/energy/EnergyWeek";
import { json } from "../week/fixtures";

vi.mock("next/navigation", () => ({ usePathname: () => "/energie/terugkijken", useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));

const body = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0034-fixtures/energy-week-no-garmin.json"), "utf8"));

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("the page without a chart", () => {
  it("draws the weekday heads and the list with no React warning about a missing key", async () => {
    const warn = vi.spyOn(console, "error").mockImplementation(() => undefined);
    vi.stubGlobal(
      "fetch",
      vi.fn(async (path: string) =>
        new URL(path, "http://x").pathname === "/api/energy/consent" ? json({ version: "energie-2", acceptedVersion: "energie-2" }) : json(body),
      ),
    );
    const { container } = render(<EnergyWeekView />);
    await waitFor(() => expect(container.ownerDocument.querySelector("[aria-busy]")).toBeNull());
    expect(container.querySelector(".ew-heads")).not.toBeNull(); // the page that has the Fragment is the one drawn
    expect(container.querySelector(".ew-chart")).toBeNull();
    expect(warn.mock.calls.filter((c) => String(c[0]).includes("key"))).toEqual([]);
  });
});
