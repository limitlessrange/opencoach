import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { LangProvider, useLang, useT } from "@/components/i18n/LangProvider";
import { dictionaries, dictionaryFor, loadDictionary, type Lang } from "@/lib/i18n";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));

function Probe() {
  const { lang, setLang } = useLang();
  return (
    <button onClick={() => setLang(lang === "nl" ? "en" : "nl")}>
      {lang}:{useT().common.nav.settings}
    </button>
  );
}

describe("LangProvider", () => {
  it("renders the initial language and switches only after the other dictionary has loaded", async () => {
    render(
      <LangProvider initial="nl">
        <Probe />
      </LangProvider>,
    );
    expect(await screen.findByRole("button")).toHaveTextContent(`nl:${dictionaries.nl.common.nav.settings}`);
    await userEvent.click(screen.getByRole("button"));
    expect(await screen.findByText(`en:${dictionaries.en.common.nav.settings}`)).toBeInTheDocument();
  });

  it("loadDictionary resolves each language to its own dictionary; an unloaded one is an error, not a silent fallback", async () => {
    for (const lang of ["nl", "en"] as Lang[]) expect(await loadDictionary(lang)).toBe(dictionaryFor(lang));
    expect(dictionaries.nl).not.toBe(dictionaries.en);
    const saved = dictionaries.en;
    delete (dictionaries as Partial<typeof dictionaries>).en;
    expect(() => dictionaryFor("en")).toThrow(/not loaded/);
    await act(async () => void (dictionaries.en = saved));
  });
});
