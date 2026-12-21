// ADR 0032 section 1: the page memory keeps the first path segment only, never ids or dates, and only in module memory.
import { render } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/ui/AppShell";
import { forgetPage, lastPage, rememberPage } from "@/lib/lastPage";

const nav = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({ usePathname: () => nav.pathname }));

beforeEach(() => forgetPage());

describe("lastPage", () => {
  it("is null before any page was seen", () => {
    expect(lastPage()).toBeNull();
  });

  it("Vandaag is /", () => {
    rememberPage("/");
    expect(lastPage()).toBe("/");
  });

  it.each([
    ["/workouts/12345", "/workouts"],
    ["/day/2026-12-01", "/day"],
    ["/exercises/BENCH_PRESS.DUMBBELL_BENCH_PRESS/settings", "/exercises"],
    ["/food?date=2026-12-01", "/food"],
    ["/week", "/week"],
  ])("%s is remembered as %s: never an id, a date or an exercise key", (path, expected) => {
    rememberPage(path);
    expect(lastPage()).toBe(expected);
  });

  it.each(["/Week", "/%C3%A9", `/${"a".repeat(40)}`])("%s is not a plain segment: no page is remembered", (path) => {
    rememberPage("/week");
    rememberPage(path);
    expect(lastPage()).toBeNull();
  });

  it("a 39 character segment is kept", () => {
    rememberPage(`/${"a".repeat(39)}`);
    expect(lastPage()).toBe(`/${"a".repeat(39)}`);
  });

  it.each(["/settings", "/settings/feedback", "/login", "/login?next=%2Fweek", "/password"])("%s is ignored and keeps the earlier page", (path) => {
    rememberPage("/week");
    rememberPage(path);
    expect(lastPage()).toBe("/week");
  });

  it("AppShell records each pathname change and not the settings pages", () => {
    nav.pathname = "/workouts/987";
    const { rerender } = render(<AppShell>x</AppShell>);
    expect(lastPage()).toBe("/workouts");
    nav.pathname = "/settings/feedback";
    rerender(<AppShell>x</AppShell>);
    expect(lastPage()).toBe("/workouts");
  });

  it("writes nothing to web storage", () => {
    const set = vi.spyOn(Storage.prototype, "setItem");
    rememberPage("/week");
    expect(set).not.toHaveBeenCalled();
    set.mockRestore();
  });
});
