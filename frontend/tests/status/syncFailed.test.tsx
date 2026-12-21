// v4 D16, amendment 2026-12-16 (BL-206 U6): a failed refresh keeps the age of the data on screen: "Ophalen lukte niet ·
// Bijgewerkt 07:12" in the text, the label and the live region; never fetched = only the failure; DISABLED counts as failed;
// cleared by the next start and by a newer sync time. Verloop draws the same component (`TopLine`).
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { TopLine } from "@/components/status/SyncControl";
import { setActiveLang } from "@/lib/i18n";
import { localTime } from "@/lib/status";

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
afterEach(() => vi.unstubAllGlobals());

const AT = "2026-12-08T06:12:00Z";
const s = { date: "2026-12-08", lastSyncedAt: AT };
const age = `Bijgewerkt ${localTime(AT)}`;
const fail = (status: number) => vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json({ code: "X" }, status))));
const button = () => screen.getByRole("button", { name: /Nu ophalen/ });
const live = (c: HTMLElement) => c.querySelector(".ui-sr") as HTMLElement;

describe("a failed refresh keeps the age", () => {
  it("a failed request with a known time: failure and age in the text, the label and the live region", async () => {
    setActiveLang("nl");
    fail(500);
    const { container } = render(<TopLine s={s} onSynced={async () => true} />);
    await userEvent.click(button());
    await waitFor(() => expect(container.querySelector(".v4-sync span")).toHaveTextContent(`Ophalen lukte niet · ${age}`));
    expect(button()).toHaveAttribute("aria-label", `Ophalen lukte niet · ${age}. Nu ophalen`);
    expect(live(container)).toHaveTextContent(`Ophalen lukte niet · ${age}`);
  });

  it("never fetched: only the failure", async () => {
    setActiveLang("nl");
    fail(500);
    const { container } = render(<TopLine s={{ date: "2026-12-08", lastSyncedAt: null }} onSynced={async () => true} />);
    await userEvent.click(button());
    await waitFor(() => expect(container.querySelector(".v4-sync span")?.textContent).toBe("Ophalen lukte niet"));
    expect(live(container).textContent).toBe("Ophalen lukte niet");
    expect(button()).toHaveAttribute("aria-label", "Ophalen lukte niet. Nu ophalen");
  });

  it("DISABLED (503) counts as failed", async () => {
    setActiveLang("nl");
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json({ code: "SYNC_DISABLED", message: "off" }, 503))));
    const { container } = render(<TopLine s={s} onSynced={async () => true} />);
    await userEvent.click(button());
    await waitFor(() => expect(container.querySelector(".v4-sync span")).toHaveTextContent(`Ophalen lukte niet · ${age}`));
  });

  it("is cleared by a newer sync time", async () => {
    setActiveLang("nl");
    fail(500);
    const { container, rerender } = render(<TopLine s={s} onSynced={async () => true} />);
    await userEvent.click(button());
    await waitFor(() => expect(container.querySelector(".v4-sync span")).toHaveTextContent("Ophalen lukte niet"));
    const newer = "2026-12-08T08:30:00Z";
    rerender(<TopLine s={{ date: "2026-12-08", lastSyncedAt: newer }} onSynced={async () => true} />);
    expect(container.querySelector(".v4-sync span")?.textContent).toBe(`Bijgewerkt ${localTime(newer)}`);
    expect(live(container).textContent).toBe("");
  });

  it("is cleared by the next start", async () => {
    setActiveLang("nl");
    fail(500);
    const { container } = render(<TopLine s={s} onSynced={async () => true} />);
    await userEvent.click(button());
    await waitFor(() => expect(container.querySelector(".v4-sync span")).toHaveTextContent("Ophalen lukte niet"));
    vi.stubGlobal("fetch", vi.fn(() => new Promise<Response>(() => undefined)));
    await userEvent.click(button());
    await waitFor(() => expect(container.querySelector(".v4-sync span")?.textContent).toBe("Ophalen…"));
  });
});
