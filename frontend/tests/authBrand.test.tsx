import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AuthBrand } from "@/components/auth/AuthBrand";
import { LoginForm } from "@/components/auth/LoginForm";
import { BrandIcon, MARK_RING, MARK_TIP } from "@/components/ui/Icons";
import { dictionaries } from "@/lib/i18n";

vi.mock("next/navigation", () => ({ usePathname: () => "/login", useSearchParams: () => new URLSearchParams("") }));

const css = readFileSync(join(__dirname, "..", "components", "auth", "auth.css"), "utf8");
// The master drawing (docs/design/brand/opencoach-mark.svg): its two `d` values, in order (ring, tip).
const masterPaths = [...readFileSync(join(__dirname, "..", "..", "docs", "design", "brand", "opencoach-mark.svg"), "utf8").matchAll(/<path d="([^"]+)"/g)].map((m) => m[1]);
const t = dictionaries.en.auth.login;

afterEach(() => vi.unstubAllGlobals());

describe("auth brand block (docs/design/brand/login.md)", () => {
  it("renders the decorative mark and the name as the only text", () => {
    const { container } = render(<AuthBrand name="OpenCoach" />);
    const brand = container.querySelector(".auth-brand");
    expect(brand).toHaveTextContent(/^OpenCoach$/);
    expect(brand?.querySelector("svg.auth-mark")).toHaveAttribute("aria-hidden", "true");
    expect(brand?.querySelector(".auth-name")).toHaveTextContent("OpenCoach");
  });

  it("the ghost is hidden from assistive tech and holds nothing focusable or readable", () => {
    const { container } = render(<AuthBrand name="OpenCoach" />);
    const ghost = container.querySelector(".auth-ghost");
    expect(ghost).toHaveAttribute("aria-hidden", "true");
    expect(ghost).toHaveAttribute("focusable", "false");
    expect(ghost?.textContent).toBe("");
    expect(ghost?.querySelectorAll("a, button, input, [tabindex]")).toHaveLength(0);
  });

  it("uses the two master paths verbatim, shared with the sidebar mark", () => {
    expect(masterPaths).toEqual([MARK_RING, MARK_TIP]);
    const { container } = render(<AuthBrand name="OpenCoach" />);
    const mark = container.querySelector("svg.auth-mark");
    expect(mark?.querySelector(`path[d="${MARK_RING}"]`)).not.toBeNull();
    expect(mark?.querySelector(`path.auth-tip[d="${MARK_TIP}"]`)).not.toBeNull();
    const side = render(<BrandIcon />).container;
    expect([...side.querySelectorAll("path")].map((p) => p.getAttribute("d"))).toEqual([MARK_RING, MARK_TIP]);
  });

  it("each instance has its own mask id and the ring points at it", () => {
    const { container } = render(
      <>
        <AuthBrand name="OpenCoach" />
        <AuthBrand name="OpenCoach" />
      </>,
    );
    const ids = [...container.querySelectorAll("mask")].map((m) => m.id);
    expect(ids).toHaveLength(2);
    expect(new Set(ids).size).toBe(2);
    const rings = container.querySelectorAll("svg.auth-mark > path[mask]");
    expect(rings[0]).toHaveAttribute("mask", `url(#${ids[0]})`);
    expect(rings[1]).toHaveAttribute("mask", `url(#${ids[1]})`);
  });

  it("an error and the busy state keep the same block and mark (the animation plays once, never restarts)", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init?: RequestInit) => {
        if (url === "/api/auth/session") return Response.json({ authEnabled: true, authenticated: false, user: null });
        if (init?.method === "POST") {
          await new Promise((r) => setTimeout(r, 20));
          return new Response(JSON.stringify({ type: "about:blank", status: 401, code: "INVALID_CREDENTIALS" }), {
            status: 401,
            headers: { "content-type": "application/problem+json" },
          });
        }
        throw new Error(`unexpected fetch ${url}`);
      }),
    );
    const { container } = render(<LoginForm />);
    const brand = container.querySelector(".auth-brand");
    const mark = container.querySelector(".auth-mark");
    const ghost = container.querySelector(".auth-ghost");
    const maskId = container.querySelector("mask")?.id;
    const classes = [brand, mark, ghost].map((n) => n?.getAttribute("class"));
    fireEvent.change(screen.getByLabelText(t.username), { target: { value: "alex" } });
    fireEvent.change(screen.getByLabelText(t.password), { target: { value: "wrong" } });
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByRole("button", { name: t.submitting })).toHaveAttribute("aria-disabled", "true");
    expect(container.querySelector(".auth-brand")).toBe(brand);
    await screen.findByRole("alert");
    expect(container.querySelector(".auth-brand")).toBe(brand);
    expect(container.querySelector(".auth-mark")).toBe(mark);
    expect(container.querySelector(".auth-ghost")).toBe(ghost);
    expect(container.querySelector("mask")?.id).toBe(maskId);
    expect([brand, mark, ghost].map((n) => n?.getAttribute("class"))).toEqual(classes);
    await waitFor(() => expect(screen.getByRole("button", { name: t.submit })).toBeEnabled());
  });
});

describe("auth.css lockup", () => {
  it("shows the final state at once under reduced motion: every animation switched off", () => {
    const block = css.match(/@media \(prefers-reduced-motion: reduce\) \{([^}]*)\}/)?.[1] ?? "";
    for (const sel of [".auth-sweep", ".auth-tip", ".auth-ghost", ".auth-name", ".auth-card > h1", ".auth-card > .ui-btn"]) {
      expect(block, sel).toContain(sel);
    }
    expect(block).toMatch(/animation:\s*none/);
  });

  it("sizes the lockup in fixed px and keeps the ghost behind, fixed and untouchable", () => {
    expect(css).toMatch(/\.auth-mark \{[^}]*width: 76px; height: 76px/);
    const ghost = css.match(/\.auth-main > \.auth-ghost \{([^}]*)\}/)?.[1] ?? "";
    expect(ghost).toContain("position: fixed");
    expect(ghost).toContain("top: -70px");
    expect(ghost).toContain("right: -120px");
    expect(ghost).toContain("width: 330px");
    expect(ghost).toContain("pointer-events: none");
    expect(ghost).toContain("z-index: 0");
  });

  it("the title stays at the phone lede size at every width, so the 30 px name is never smaller", () => {
    const title = css.match(/\.auth-card h1 \{([^}]*)\}/)?.[1] ?? "";
    expect(title).toContain("font-size: 1.75rem");
    expect(title).not.toContain("--fs-large-title");
  });

  it("the content rule leaves the ghost out explicitly and the stagger does not count sibling divs", () => {
    expect(css).toContain(".auth-main > :not(.auth-ghost) {");
    expect(css).not.toMatch(/nth-of-type|nth-child/);
    expect(css).toMatch(/\.auth-card > \.auth-field \+ \.auth-field \+ \.auth-field \{ animation-delay: 880ms/);
  });

  it("never loops or glows", () => {
    expect(css).not.toMatch(/infinite|drop-shadow|filter:/);
    expect(css).not.toMatch(/@keyframes auth-[a-z]+ \{[^}]*rotate\(/);
  });
});
