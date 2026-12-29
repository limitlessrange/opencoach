// #220 (rulings-2026-12-25 section 1): a destructive text verb is ink. The text-button roles draw in accent-text, so every such button
// whose words remove, unlink, switch off or discard something of the person carries `wk-del` (one rule in app/ui.css). This walks the
// components' source, so the next one is caught.
import { readdirSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { describe, expect, it } from "vitest";

const root = resolve(__dirname, "..");
const files = (dir: string): string[] =>
  readdirSync(dir, { withFileTypes: true }).flatMap((e) => (e.isDirectory() ? files(join(dir, e.name)) : e.name.endsWith(".tsx") ? [join(dir, e.name)] : []));

/** The text-button roles that draw in accent-text (app/ui.css, users.css). */
const TEXT_ROLE = /\b(wk-textbtn|v4-textbtn|v3-linkbtn|usr-act)\b/;
/** The words of a destructive verb, by the key that names them (`estimate.remove`, `c.removeKey`, `u.disable`, `t.second.adminReset`, ...). */
const REMOVES = /(delete|remove|discard|wipe|disable|adminReset|unlink)(?!Note)/i;

/** Every `<button ...>...</button>`, split at the end of its opening tag (the first ">" that is not an arrow and has children after it). */
function buttons(source: string): { open: string; words: string }[] {
  return (source.match(/<button\b[\s\S]*?<\/button>/g) ?? []).map((block) => {
    const end = block.search(/(?<!=)>\s*(\{|\n|[^\s<>{=])/);
    return { open: block.slice(0, end), words: block.slice(end + 1) };
  });
}

describe("destructive text verbs are ink (#220)", () => {
  const found = files(join(root, "components")).flatMap((path) =>
    buttons(readFileSync(path, "utf8"))
      .filter((b) => TEXT_ROLE.test(b.open) && REMOVES.test(b.words))
      .map((b) => ({ path: path.slice(root.length + 1), ...b })),
  );

  it("finds them", () => {
    expect(found.length).toBeGreaterThan(15);
  });

  it("each has wk-del", () => {
    expect(found.filter((b) => !b.open.includes("wk-del")).map((b) => `${b.path}: ${b.words.trim().slice(0, 60)}`)).toEqual([]);
  });

  it("one rule draws it in ink, over the accent rules", () => {
    expect(readFileSync(join(root, "app/ui.css"), "utf8")).toContain(".ui-shell button.wk-del.wk-del:not(:disabled), button.wk-del.wk-del:not(:disabled) { color: var(--ink); }");
  });
});
