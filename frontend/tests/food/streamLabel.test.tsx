import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { StreamsTable } from "@/components/Tables";
import { setActiveLang } from "@/lib/i18n";

// ADR 0022 F2: the FOOD_LOG stream gets words in the sync-status table instead of the raw code.
describe("the FOOD_LOG stream in the sync status", () => {
  const remote = { state: "ready" as const, data: [{ stream: "FOOD_LOG", oldestSyncedDate: null, newestSyncedDate: null, backfillComplete: false, lastAttemptAt: null, lastSuccessAt: null, lastError: null }] };

  it.each([
    ["nl", "Eten (Garmin)"],
    ["en", "Food (Garmin)"],
  ] as const)("%s: '%s', never the raw code", (lang, label) => {
    setActiveLang(lang);
    render(<StreamsTable remote={remote} />);
    expect(screen.getByRole("cell", { name: label })).toBeInTheDocument();
    expect(screen.queryByText("FOOD_LOG")).toBeNull();
  });
});
