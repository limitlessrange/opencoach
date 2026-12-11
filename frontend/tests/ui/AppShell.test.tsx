import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/ui/AppShell";

const nav = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({ usePathname: () => nav.pathname }));

const current = () => screen.queryAllByRole("link").filter((l) => l.getAttribute("aria-current") === "page").map((l) => l.textContent);

// ADR 0028 section 1: Vandaag · Coach · Eten · Week · Verloop (the app's IA). Workouts, Journal and Body are Verloop segments.
describe("AppShell", () => {
  it("has the five tabs in order plus Settings, in ONE nav labelled Main that comes last in the DOM", () => {
    nav.pathname = "/";
    const { container } = render(
      <AppShell>
        <main>content</main>
      </AppShell>,
    );
    const navEl = screen.getByRole("navigation", { name: "Main" });
    expect(screen.getAllByRole("navigation")).toHaveLength(1);
    expect(Array.from(navEl.querySelectorAll("a")).map((a) => [a.textContent, a.getAttribute("href")])).toEqual([
      ["Today", "/"],
      ["Coach", "/coach"],
      ["Food", "/food"],
      ["Week", "/week"],
      ["Over time", "/verloop"],
      ["Settings", "/settings"],
    ]);
    // The five tabs are the list (the phone tab bar); Settings sits outside it (sidebar bottom, corner button on a phone).
    expect(Array.from(navEl.querySelectorAll("ul a")).map((a) => a.textContent)).toEqual(["Today", "Coach", "Food", "Week", "Over time"]);
    expect(navEl.querySelectorAll("ul a")).toHaveLength(5); // D33: five tabs, Wat werkt is a pushed page
    expect(container.querySelector(".ui-shell")?.lastElementChild).toBe(navEl);
    expect(screen.getByText("OpenCoach").children).toHaveLength(0);
    expect(navEl.querySelectorAll("svg[aria-hidden='true']").length).toBeGreaterThanOrEqual(6);
    expect(screen.getByRole("main")).toBeInTheDocument();
  });

  it.each([
    ["/", "Today"],
    ["/check-in", "Today"],
    ["/cijfers", "Today"],
    ["/presteren", "Today"],
    ["/herstel", "Today"],
    ["/slaap", "Today"],
    ["/insights", "Today"],
    ["/gewicht", "Today"],
    ["/coach", "Coach"],
    ["/food", "Food"],
    ["/food/add", "Food"],
    ["/week", "Week"],
    ["/verloop", "Over time"],
    ["/day", "Over time"],
    ["/workouts", "Over time"],
    ["/workouts/123", "Over time"],
    ["/journal", "Over time"],
    ["/body", "Over time"],
    ["/body/edit", "Over time"],
    ["/exercises", "Over time"],
    ["/settings", "Settings"],
  ])("marks exactly %s as the %s tab", (pathname, label) => {
    nav.pathname = pathname;
    render(<AppShell>x</AppShell>);
    expect(current()).toEqual([label]);
  });

  it("marks no tab on an unknown route", () => {
    nav.pathname = "/nowhere";
    render(<AppShell>x</AppShell>);
    expect(current()).toEqual([]);
  });
});

describe("AppShell: Kracht", () => {
  it.each(["/workouts/strength", "/workouts/strength/BENCH_PRESS.DUMBBELL_BENCH_PRESS"])("%s keeps Verloop current", (path) => {
    nav.pathname = path;
    render(
      <AppShell>
        <main>content</main>
      </AppShell>,
    );
    expect(current()).toEqual(["Over time"]);
  });
});
