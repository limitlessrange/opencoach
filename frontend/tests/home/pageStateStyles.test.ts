import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

// The loading and error states had their rules in home.css, which most pages that show them never load: on Vandaag without a
// server the two buttons touched and the skeleton blocks had no height (found by the UX trial of 2026-12-16).
const frontend = join(__dirname, "../..");
const read = (path: string) => readFileSync(join(frontend, path), "utf8");

function components(dir: string): string[] {
  return readdirSync(join(frontend, dir), { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) return components(path);
    return entry.name.endsWith(".tsx") ? [relative(frontend, join(frontend, path))] : [];
  });
}

const pageState = read("components/home/PageState.tsx");
const sheet = read("components/home/page-state.css");
const styled = new Set([...sheet.matchAll(/\.(hm-[a-z-]+)/g)].map((m) => m[1]));

describe("the loading and error states bring their own styles", () => {
  it("PageState loads the sheet that styles every hm- class it uses", () => {
    expect(pageState).toContain('import "./page-state.css";');
    const used = new Set([...pageState.matchAll(/\bhm-[a-z-]+/g)].map((m) => m[0]));
    expect(used.size).toBeGreaterThan(0);
    expect([...used].filter((name) => !styled.has(name))).toEqual([]);
  });

  it("keeps room between the two buttons of the error state", () => {
    expect(sheet).toMatch(/\.hm-error-actions \{[^}]*gap: var\(--sp-2\)/);
  });

  it("every component that uses one of these classes loads the sheet, itself or through PageState", () => {
    const users = [...components("app"), ...components("components")].filter((path) =>
      [...read(path).matchAll(/\bhm-[a-z-]+/g)].some((m) => styled.has(m[0])),
    );
    expect(users).toContain("components/home/PageState.tsx");
    expect(users.filter((path) => !/import .*(page-state\.css|\/PageState)"/.test(read(path)))).toEqual([]);
  });
});
