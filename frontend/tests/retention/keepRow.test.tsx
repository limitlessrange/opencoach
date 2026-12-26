// ADR 0049 section 2.6 "Where": the row "Hoe lang bewaren" in Gegevens, above "Je gegevens downloaden", with the value; drawn with login off too.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DataGroup } from "@/components/settings/SettingsGroups";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { sessionOff, sessionOn, stubApi } from "../account/helpers";
import { failed500, fixture } from "./helpers";

const t = () => dictionaries.nl.keep;
beforeEach(() => setActiveLang("nl"));
afterEach(() => vi.restoreAllMocks());
const keepLink = () => screen.findByRole("link", { name: new RegExp(`^${t().title}`) });

describe("Instellingen > Gegevens: the retention row", () => {
  it("leads to its page and says 'Alles bewaren' while nothing is chosen", async () => {
    stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account/retention": () => Response.json(fixture.everything) });
    render(<DataGroup>{null}</DataGroup>);
    const link = await keepLink();
    expect(link).toHaveAttribute("href", "/settings/bewaren");
    await waitFor(() => expect(link).toHaveTextContent(t().value.all));
  });

  it("says 'Aangepast' once one of them is chosen", async () => {
    stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account/retention": () => Response.json(fixture.chosen) });
    render(<DataGroup>{null}</DataGroup>);
    await waitFor(async () => expect(await keepLink()).toHaveTextContent(t().value.set));
  });

  it("stands above 'Je gegevens downloaden'", async () => {
    stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account/retention": () => Response.json(fixture.chosen) });
    render(<DataGroup>{null}</DataGroup>);
    const keep = await keepLink();
    const download = await screen.findByRole("link", { name: dictionaries.nl.account.export.title });
    expect(keep.compareDocumentPosition(download) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("login off: the row is drawn all the same (it is the owner's data)", async () => {
    stubApi({ "GET /api/auth/session": sessionOff, "GET /api/account/retention": () => Response.json(fixture.everything) });
    render(<DataGroup>{null}</DataGroup>);
    expect(await keepLink()).toHaveAttribute("href", "/settings/bewaren");
    expect(screen.queryByRole("link", { name: dictionaries.nl.account.export.title })).toBeNull();
  });

  it("a failed read: the row is there and opens the page, with no value", async () => {
    stubApi({ "GET /api/auth/session": sessionOn, "GET /api/account/retention": failed500 });
    render(<DataGroup>{null}</DataGroup>);
    const link = await keepLink();
    await new Promise((r) => setTimeout(r, 0));
    expect(link.textContent).toBe(t().title);
    expect(link).toHaveAttribute("href", "/settings/bewaren");
  });
});
