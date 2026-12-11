// ADR 0034 section 9: "x van 5 aan" only from a server that counts five; an older server (no onCountAll) says "x van 4 aan".
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { FunctionsGroup } from "@/components/settings/SettingsGroups";
import { refreshFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { json, serve } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";

const fill = (s: string, n: number) => s.replace("{n}", String(n));

describe("the Functies row in Instellingen", () => {
  it("an older server (no onCountAll) shows the count of four, never a wrong 'of 5'", async () => {
    const { onCountAll: _drop, ...older } = functionsAllOn({ onCount: 3 });
    void _drop;
    serve({ "GET /api/functions": json(older) });
    await refreshFunctions();
    render(<FunctionsGroup />);
    expect(await screen.findByText(fill(dictionaries.en.onboarding.words["settings.functions.value"], 3))).toBeInTheDocument();
  });

  it("a server that counts five shows 'of 5'", async () => {
    serve({ "GET /api/functions": json(functionsAllOn({ onCount: 3, onCountAll: 4 })) });
    await refreshFunctions();
    render(<FunctionsGroup />);
    expect(await screen.findByText(fill(dictionaries.en.energy.words["settings.functions.valueAll"], 4))).toBeInTheDocument();
  });
});
