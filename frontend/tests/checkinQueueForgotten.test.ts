// v5 §13.5: "Only a new day or a log-out ends [the queue], and nothing waiting is sent after that." Every way a session ends forgets it.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { login, logout, logoutAll } from "@/lib/auth";
import { nav, redirectOnUnauthenticated } from "@/lib/authRedirect";
import { checkinQueue, CheckinSaver, peekCheckinQueue } from "@/lib/checkinSaver";

const DAY = "2026-12-16";

/** A queue of today with one answer under way and a second one waiting behind it. */
function queueWithWaitingTap() {
  const sent: unknown[] = [];
  const open: (() => void)[] = [];
  const saver = checkinQueue(
    DAY,
    () =>
      new CheckinSaver(
        {},
        (_id, value) => {
          sent.push(value);
          return new Promise<void>((resolve) => open.push(resolve));
        },
        1200,
      ),
  );
  saver.tap("energy", 2);
  saver.tap("energy", 3); // waits
  return { saver, sent, open };
}

const settle = () => new Promise((r) => setTimeout(r, 10));

beforeEach(() => {
  vi.spyOn(nav, "to").mockImplementation(() => {});
  vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(new Response(null, { status: 204 }))));
});
afterEach(() => vi.restoreAllMocks());

describe("every end of a session forgets the day's check-in queue", () => {
  it.each([
    ["a 401 redirect to the login page", () => redirectOnUnauthenticated()],
    ["login (another person)", () => login("someone", "a long enough password")],
    ["logout", () => logout()],
    ["logoutAll", () => logoutAll()],
  ])("%s: the queue is gone, the tap that waited is never sent and nothing shows", async (_name, end) => {
    const q = queueWithWaitingTap();
    expect(peekCheckinQueue(DAY)).toBe(q.saver);
    await end();
    expect(peekCheckinQueue(DAY)).toBeNull();
    q.open[0](); // the first answer lands after the session ended
    await settle();
    expect(q.sent).toEqual([2]);
    expect(q.saver.getView().picked).toEqual({});
    expect(checkinQueue(DAY, () => new CheckinSaver({}, () => Promise.resolve(), 1200))).not.toBe(q.saver);
  });
});
