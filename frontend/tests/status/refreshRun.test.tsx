// ADR 0048 R29 (#98): after POST /api/sync the control reads GET /api/sync/status every 3 s until ITS run is over (running false and a
// lastRun that ended and is not the one that had ended before the tap), at most 60 s, then reads the page once, and says what happened.
// R30 (#99): a failed refresh is remembered for the visit and shown by the control of every page; the next start, a newer sync time and
// a sign-out end it. Unmounting stops the following.
import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { LoginForm } from "@/components/auth/LoginForm";
import { VerdictHeader } from "@/components/status/VerdictHeader";
import { TopLine } from "@/components/status/SyncControl";
import { login, logout, logoutAll } from "@/lib/auth";
import { nav, redirectOnUnauthenticated } from "@/lib/authRedirect";
import { setActiveLang } from "@/lib/i18n";
import { resetSyncFailure } from "@/lib/syncFailure";
import { localTime } from "@/lib/status";
import type { SyncStatus } from "@/lib/api";
import * as f from "../fixtures/status";

vi.mock("next/navigation", () => ({
  useSearchParams: () => new URLSearchParams(""),
  useRouter: () => ({ push: () => {}, replace: () => {} }),
}));

const AT = "2026-12-08T06:12:00Z";
const s = { date: "2026-12-08", lastSyncedAt: AT };
const age = `Bijgewerkt ${localTime(AT)}`;
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });

type Run = { id: number; status: string; finishedAt: string | null };
const ended = (id: number, status = "SUCCEEDED"): Run => ({ id, status, finishedAt: "2026-12-08T06:30:00Z" });
const going = (id: number): Run => ({ id, status: "RUNNING", finishedAt: null });
const sync = (running: boolean, last: Run | null): SyncStatus => ({
  enabled: true,
  disabledReason: null,
  running,
  lastRun: last && { id: last.id, trigger: "MANUAL", status: last.status, startedAt: "2026-12-08T06:29:00Z", finishedAt: last.finishedAt, error: null },
  streams: [],
});

/**
 * `reads[n]` answers the n-th GET /api/sync/status (0 = the one before the POST; the last one repeats); an Error is a failed read.
 * `post` is the status of POST /api/sync.
 */
function stub(reads: (SyncStatus | Error)[], post: 202 | 409 | 503 = 202) {
  const calls = { status: 0, post: 0 };
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string, init?: RequestInit) => {
      if (path === "/api/sync" && init?.method === "POST") {
        calls.post++;
        return Promise.resolve(json(post === 503 ? { result: "DISABLED", reason: "No API key" } : { result: post === 202 ? "STARTED" : "ALREADY_RUNNING" }, post));
      }
      if (path === "/api/sync/status") {
        const r = reads[Math.min(calls.status++, reads.length - 1)];
        return r instanceof Error ? Promise.reject(r) : Promise.resolve(json(r));
      }
      return Promise.resolve(new Response(null, { status: 204 }));
    }),
  );
  return calls;
}

const button = () => screen.getByRole("button", { name: /Nu ophalen/ });
// the dot has a no-break space before it (#281, dotJoins.test.tsx asserts where); here only the words count
const text = (c: HTMLElement) => c.querySelector(".v4-sync span")?.textContent?.replace(/\s/g, " ");
const live = (c: HTMLElement) => c.querySelector(".ui-sr")?.textContent;
const beats = (n: number) => act(async () => void (await vi.advanceTimersByTimeAsync(n * 3000)));
const tap = async () => {
  fireEvent.click(button());
  await act(async () => void (await vi.advanceTimersByTimeAsync(0))); // the baseline read, then the POST
};
function open(onSynced = vi.fn(async () => true), props = s) {
  const view = render(<TopLine s={props} onSynced={onSynced} />);
  return { ...view, onSynced };
}

beforeEach(() => {
  setActiveLang("nl");
  resetSyncFailure();
  vi.useFakeTimers();
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe("the refresh says what happened (R29)", () => {
  it.each([
    ["SUCCEEDED", "Net bijgewerkt"],
    ["PARTIAL", "Net bijgewerkt"],
  ])("%s: its own run ends the wait; the run that had ended before the tap is not it; the page is read once", async (status, said) => {
    // before the tap run 1 had ended; beat 1 still shows it (not ours), beat 2 shows ours running, beat 3 ours ended
    stub([sync(false, ended(1)), sync(false, ended(1)), sync(true, going(2)), sync(false, ended(2, status))]);
    const { container, onSynced } = open();
    await tap();
    expect(text(container)).toBe("Ophalen…");
    await beats(1);
    expect(text(container)).toBe("Ophalen…");
    await beats(1);
    expect(text(container)).toBe("Ophalen…");
    expect(onSynced).not.toHaveBeenCalled();
    await beats(1);
    expect(text(container)).toBe(said);
    expect(live(container)).toBe(said);
    expect(onSynced).toHaveBeenCalledTimes(1);
  });

  it("FAILED: 'Ophalen lukte niet' with the age beside it, in the text, the label and the live region; the page is read once", async () => {
    stub([sync(false, ended(1)), sync(false, ended(2, "FAILED"))]);
    const { container, onSynced } = open();
    await tap();
    await beats(1);
    expect(text(container)).toBe(`Ophalen lukte niet · ${age}`);
    expect(button()).toHaveAttribute("aria-label", `Ophalen lukte niet · ${age}. Nu ophalen`);
    expect(live(container)).toBe(`Ophalen lukte niet · ${age}`);
    expect(onSynced).toHaveBeenCalledTimes(1);
  });

  it("still running after 60 s: back to the time it knows, no claim; the page is read once", async () => {
    const calls = stub([sync(false, ended(1)), sync(true, going(2))]);
    const { container, onSynced } = open();
    await tap();
    await beats(19);
    expect(text(container)).toBe("Ophalen…");
    await beats(2);
    expect(text(container)).toBe(age);
    expect(live(container)).toBe("");
    expect(onSynced).toHaveBeenCalledTimes(1);
    const after = calls.status;
    await beats(5);
    expect(calls.status).toBe(after); // no more reads
  });

  it("a status read that fails once is tried again at the next beat", async () => {
    stub([sync(false, ended(1)), new Error("down"), sync(false, ended(2))]);
    const { container } = open();
    await tap();
    await beats(1);
    expect(text(container)).toBe("Ophalen…");
    await beats(1);
    expect(text(container)).toBe("Net bijgewerkt");
  });

  it("no status before the POST: the first good beat is the mark, so an old run is never claimed", async () => {
    stub([new Error("down"), sync(false, ended(1)), sync(false, ended(1)), sync(false, ended(2, "FAILED"))]);
    const { container } = open();
    await tap();
    await beats(2);
    expect(text(container)).toBe("Ophalen…"); // run 1 was already over at the mark: not ours
    await beats(1);
    expect(text(container)).toBe(`Ophalen lukte niet · ${age}`);
  });

  it("a lastRun with a word that is none of the three is not an outcome: it waits as if not over", async () => {
    stub([sync(false, ended(1)), sync(false, ended(2, "CANCELLED"))]);
    const { container, onSynced } = open();
    await tap();
    await beats(3);
    expect(text(container)).toBe("Ophalen…");
    expect(onSynced).not.toHaveBeenCalled();
  });

  it("DISABLED (503) stays a failure at once: no following", async () => {
    const calls = stub([sync(false, ended(1))], 503);
    const { container } = open();
    await tap();
    expect(text(container)).toBe(`Ophalen lukte niet · ${age}`);
    await beats(3);
    expect(calls.status).toBe(1); // only the one before the POST
  });

  it("ALREADY_RUNNING (409) follows the run that was running: its end is the outcome", async () => {
    stub([sync(true, going(1)), sync(true, going(1)), sync(false, ended(1, "FAILED"))], 409);
    const { container } = open();
    await tap();
    await beats(1);
    expect(text(container)).toBe("Ophalen…");
    await beats(1);
    expect(text(container)).toBe(`Ophalen lukte niet · ${age}`);
  });

  it("ALREADY_RUNNING with our own run started meanwhile: the older run that had ended is not the outcome, ours is", async () => {
    stub([sync(false, ended(1)), sync(true, going(2)), sync(false, ended(2))], 409);
    const { container } = open();
    await tap();
    await beats(1);
    expect(text(container)).toBe("Ophalen…");
    await beats(1);
    expect(text(container)).toBe("Net bijgewerkt");
  });

  it("ALREADY_RUNNING and the first read says not running, the same last run: someone else's run holds the server, back at once, no claim", async () => {
    const calls = stub([sync(false, ended(1)), sync(false, ended(1))], 409);
    const { container, onSynced } = open();
    await tap();
    expect(text(container)).toBe("Ophalen…");
    await beats(1);
    expect(text(container)).toBe(age);
    expect(live(container)).toBe("");
    expect(onSynced).toHaveBeenCalledTimes(1);
    const after = calls.status;
    await beats(5);
    expect(calls.status).toBe(after); // no 60 s spinner
  });

  it("ALREADY_RUNNING with no run ever before and nothing running: also someone else's", async () => {
    stub([sync(false, null), sync(false, null)], 409);
    const { container } = open();
    await tap();
    await beats(1);
    expect(text(container)).toBe(age);
  });

  it("two clicks in one frame POST once", async () => {
    const calls = stub([sync(false, ended(1)), sync(false, ended(2))]);
    open();
    const b = button();
    await act(async () => {
      b.click(); // both inside one act: no render between them, the second sees the same props
      b.click();
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(calls.post).toBe(1);
  });

  it("unmounting stops the following and claims nothing, also for a run that ends meanwhile", async () => {
    const calls = stub([sync(false, ended(1)), sync(false, ended(2))]);
    const { unmount, onSynced } = open();
    await tap();
    unmount();
    const after = calls.status;
    await beats(5);
    expect(calls.status).toBe(after);
    expect(onSynced).not.toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
    // a control that mounts later does not claim it either
    const { container } = open();
    expect(text(container)).toBe(age);
  });
});

describe("a failed refresh is remembered for the visit (R30)", () => {
  const failOnce = async () => {
    stub([sync(false, ended(1)), sync(false, ended(2, "FAILED"))]);
    const first = open();
    await tap();
    await beats(1);
    expect(text(first.container)).toBe(`Ophalen lukte niet · ${age}`);
    first.unmount();
  };

  it("the control of another page shows it (Verloop, and back on Vandaag), without announcing it again", async () => {
    await failOnce();
    const verloop = open();
    expect(text(verloop.container)).toBe(`Ophalen lukte niet · ${age}`);
    expect(button()).toHaveAttribute("aria-label", `Ophalen lukte niet · ${age}. Nu ophalen`);
    expect(live(verloop.container)).toBe("");
    verloop.unmount();
    const vandaag = open();
    expect(text(vandaag.container)).toBe(`Ophalen lukte niet · ${age}`);
  });

  it("two controls on one page agree: the hero's 'Nu ophalen' says its own failure beside the button", async () => {
    stub([sync(false, ended(1)), sync(false, ended(2, "FAILED"))]);
    const header = render(<VerdictHeader s={f.nightPending} home={f.homeFor(f.nightPending)} onSynced={async () => true} />);
    // the line is there, empty, before anything happens: a screen reader only hears a line that fills
    const line = screen.getByRole("status");
    expect(line.textContent).toBe("");
    fireEvent.click(screen.getByRole("button", { name: "Nu ophalen" }));
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    expect(screen.getByRole("status")).toBe(line);
    expect(line).toHaveTextContent("Bezig met ophalen.");
    await beats(1);
    expect(screen.getByRole("status")).toHaveTextContent("Ophalen lukte niet. Probeer het zo nog eens.");
    header.unmount();
    const top = open(undefined, { ...s, lastSyncedAt: f.nightPending.lastSyncedAt ?? AT });
    expect(text(top.container)).toMatch(/^Ophalen lukte niet/);
  });

  it("the hero's 'Nu ophalen' shows a failure remembered from another page, and DISABLED keeps the server's reason", async () => {
    await failOnce();
    const sameTime = { ...f.nightPending, lastSyncedAt: AT };
    const header = render(<VerdictHeader s={sameTime} home={f.homeFor(sameTime)} onSynced={async () => true} />);
    expect(screen.getByRole("status")).toHaveTextContent("Ophalen lukte niet. Probeer het zo nog eens.");
    header.unmount();
    resetSyncFailure();
    stub([sync(false, ended(1))], 503);
    render(<VerdictHeader s={sameTime} home={f.homeFor(sameTime)} onSynced={async () => true} />);
    fireEvent.click(screen.getByRole("button", { name: "Nu ophalen" }));
    await act(async () => void (await vi.advanceTimersByTimeAsync(0)));
    expect(screen.getByRole("status")).toHaveTextContent("No API key");
  });

  it("a newer sync time ends it", async () => {
    await failOnce();
    const newer = "2026-12-08T08:30:00Z";
    const { container } = open(undefined, { ...s, lastSyncedAt: newer });
    expect(text(container)).toBe(`Bijgewerkt ${localTime(newer)}`);
  });

  it("the next start ends it", async () => {
    await failOnce();
    stub([sync(false, ended(2, "FAILED")), sync(false, ended(2, "FAILED")), sync(false, ended(3))]);
    const { container } = open();
    expect(text(container)).toMatch(/^Ophalen lukte niet/);
    await tap();
    expect(text(container)).toBe("Ophalen…");
    await beats(2); // beat 1 still shows the failed run 2 (not ours), beat 2 our run 3
    expect(text(container)).toBe("Net bijgewerkt");
  });

  it.each([
    ["logout", () => logout()],
    ["logoutAll", () => logoutAll()],
    ["login (another person)", () => login("someone", "a long enough password")],
    ["a 401 redirect to the login page", () => redirectOnUnauthenticated()],
    ["the login page opening (a session that ended without a logout)", () => void render(<LoginForm />)],
  ])("%s forgets it", async (_name, end) => {
    await failOnce();
    stub([sync(false, ended(1))]);
    vi.spyOn(nav, "to").mockImplementation(() => {});
    await act(async () => void (await end()));
    const { container } = open();
    expect(text(container)).toBe(age);
  });
});
