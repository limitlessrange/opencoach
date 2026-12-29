// #326: a language that had to be waited for is used in every render, and a loaded one never suspends.
import { act, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { LangProvider, useT } from "@/components/i18n/LangProvider";
import { dictionaries } from "@/lib/i18n";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));

function Probe({ n }: { n: number }) {
  return (
    <p>
      {n}:{useT().common.nav.settings}
    </p>
  );
}
const tree = (lang: "nl" | "en", n: number) => (
  <LangProvider initial={lang}>
    <Probe n={n} />
  </LangProvider>
);

describe("LangProvider and a dictionary that is not there yet", () => {
  it("waits for it, and renders again afterwards without React complaining", async () => {
    const saved = dictionaries.en;
    delete (dictionaries as Partial<typeof dictionaries>).en;
    const errors = vi.spyOn(console, "error");
    let view!: ReturnType<typeof render>;
    await act(async () => void (view = render(tree("en", 1))));
    expect(await screen.findByText(`1:${saved.common.nav.settings}`)).toBeInTheDocument();
    await act(async () => view.rerender(tree("en", 2)));
    expect(screen.getByText(`2:${saved.common.nav.settings}`)).toBeInTheDocument();
    expect(errors).not.toHaveBeenCalled();
    errors.mockRestore();
  });

  it("shows a page whose dictionary is loaded already in the first synchronous render", () => {
    const { container } = render(tree("nl", 1));
    expect(container).toHaveTextContent(`1:${dictionaries.nl.common.nav.settings}`);
  });
});
