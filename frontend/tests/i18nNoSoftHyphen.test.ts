// D81 section 4 (N24's lint, U+00AD): a soft hyphen is inserted at render by the app's text layer and never stored. No
// dictionary source may contain one (the web breaks words with `hyphens: auto` + `lang`, so it has no use for it either).
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, resolve } from "node:path";
import { describe, expect, it } from "vitest";

const ROOT = resolve(__dirname, "../lib/i18n");

function sources(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? sources(path) : path.endsWith(".ts") ? [path] : [];
  });
}

describe("i18n sources hold no soft hyphen (U+00AD)", () => {
  const files = sources(ROOT);
  it("scans the dictionaries", () => expect(files.length).toBeGreaterThan(30));
  for (const file of files) {
    it(file.slice(ROOT.length + 1), () => expect(readFileSync(file, "utf8").includes(String.fromCharCode(0xad))).toBe(false));
  }
});
