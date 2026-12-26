// ADR 0049 "Words" tables: the web client copies every client-owned string verbatim. One section per feature (1.5 for #45; 2.7 and 3.7
// join as `SECTIONS` rows when they are built). The test parses the tables from the ADR file and FAILS (never skips) when the file or the
// section is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries, type Dict, type Lang } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0049-own-data-and-second-step.md");

interface Row {
  key: string;
  nl: string;
  en: string;
}

/** The rows of every table between `heading` and the next "## " section (1.5 holds two tables: the words and the ZIP's README). */
function parseWords(heading: string): Row[] {
  const text = readFileSync(ADR, "utf8"); // throws (test fails) when the file is missing
  const start = text.indexOf(heading);
  expect(start, `${heading} in the ADR`).toBeGreaterThanOrEqual(0);
  const rest = text.slice(start + heading.length);
  const end = rest.search(/\n## /);
  const rows: Row[] = [];
  for (const line of (end < 0 ? rest : rest.slice(0, end)).split("\n")) {
    if (!line.startsWith("|")) continue;
    const cells = line.split("|").slice(1, -1).map((c) => c.trim());
    if (cells.length !== 3 || cells[0] === "Key" || /^-+$/.test(cells[0])) continue;
    rows.push({ key: cells[0], nl: cells[1], en: cells[2] });
  }
  return rows;
}

interface Section {
  name: string;
  heading: string;
  /** Table key -> the web client's string; templates keep their {n} placeholders and the page fills them. */
  client: Record<string, (d: Dict) => string>;
  /** Rows the web does not draw: the app's (`export.fetching`, `export.ready`: the web goes to a plain link) and the server's README. */
  notWeb: string[];
}

const SECTIONS: Section[] = [
  {
    name: "1.5 (#45, your own data)",
    heading: "### 1.5 Words (#45",
    client: {
      "account.password": (d) => d.account.password,
      "account.wrongPassword": (d) => d.account.wrongPassword,
      "account.tooMany": (d) => d.account.tooMany,
      "account.tooManyOne": (d) => d.account.tooManyOne,
      "account.unreachable": (d) => d.account.unreachable,
      "account.failed": (d) => d.account.failed,
      "account.oldServer": (d) => d.account.oldServer,
      "export.title": (d) => d.account.export.title,
      "export.intro": (d) => d.account.export.intro,
      "export.note": (d) => d.account.export.note,
      "export.submit": (d) => d.account.export.submit,
      "export.started": (d) => d.account.export.started,
      "export.failed": (d) => d.account.export.failed,
      "err.EXPORT_BUSY": (d) => d.account.err.EXPORT_BUSY,
      "err.EXPORT_LIMIT": (d) => d.account.err.EXPORT_LIMIT,
      "delete.title": (d) => d.account.delete.title,
      "delete.intro": (d) => d.account.delete.intro,
      "delete.backups": (d) => d.account.delete.backups,
      "delete.feedback": (d) => d.account.delete.feedback,
      "delete.downloadFirst": (d) => d.account.delete.downloadFirst,
      "delete.submit": (d) => d.account.delete.submit,
      "delete.confirm": (d) => d.account.delete.confirm,
      "delete.confirmVerb": (d) => d.account.delete.confirmVerb,
      "delete.done": (d) => d.account.delete.done,
      "delete.owner": (d) => d.account.delete.owner,
      "delete.lastAdmin": (d) => d.account.delete.lastAdmin,
    },
    notWeb: ["export.fetching", "export.ready", "zip.1", "zip.2", "zip.3", "zip.4", "zip.5"],
  },
  {
    name: "2.7 (#46, how long your data stays)",
    heading: "### 2.7 Words (#46",
    client: {
      "keep.title": (d) => d.keep.title,
      "keep.intro": (d) => d.keep.intro,
      "keep.history": (d) => d.keep.history,
      "keep.chats": (d) => d.keep.chats,
      "keep.never": (d) => d.keep.never,
      "keep.value.all": (d) => d.keep.value.all,
      "keep.value.set": (d) => d.keep.value.set,
      "keep.value.3": (d) => d.keep.value["3"],
      "keep.value.12": (d) => d.keep.value["12"],
      "keep.value.24": (d) => d.keep.value["24"],
      "keep.value.60": (d) => d.keep.value["60"],
      "keep.confirm.history": (d) => d.keep.confirm.history,
      "keep.confirm.historyNone": (d) => d.keep.confirm.historyNone,
      "keep.confirm.chats": (d) => d.keep.confirm.chats,
      "keep.confirm.chatsNone": (d) => d.keep.confirm.chatsNone,
      "keep.confirm.final": (d) => d.keep.confirm.final,
      "keep.confirm.verb": (d) => d.keep.confirm.verb,
      "keep.saved": (d) => d.keep.saved,
      "keep.savedLonger": (d) => d.keep.savedLonger,
    },
    notWeb: [],
  },
  {
    name: "3.7 (#47, second step and devices)",
    heading: "### 3.7 Words (#47",
    client: {
      ...Object.fromEntries(
        [
          "title", "on", "off", "intro", "oldApps", "start", "scan", "qrAlt", "openApp", "noApp", "keyLabel", "copy", "copied", "code", "turnOn", "clock",
          "codesTitle", "codesIntro", "saveFile", "codesDone", "codesLeave", "codesStay", "onSince", "codesLeft", "codesFew", "codesUnseen", "newCodes", "newCodesNote",
          "turnOff", "turnOffConfirm", "turnOffVerb", "loginTitle", "useRecovery", "usePhone", "recoveryCode", "back", "empty", "wrong", "wrongRecovery",
          "serverKey", "noKey", "expired", "adminOn", "adminReset", "adminResetConfirm",
        ].map((k) => [`second.${k}`, (d: Dict) => d.second[k as keyof Dict["second"]]] as const),
      ),
      ...Object.fromEntries(
        ["title", "intro", "this", "web", "app", "seen", "since", "end", "endConfirm", "endOthers", "endOthersConfirm", "onlyThis"].map(
          (k) => [`devices.${k}`, (d: Dict) => d.devices[k as keyof Dict["devices"]]] as const,
        ),
      ),
      "security.secondFactor.ok": (d) => d.admin.security.secondFactor.ok,
      "security.secondFactor.act": (d) => d.admin.security.secondFactor.act,
    },
    notWeb: [],
  },
];

describe("ADR 0049 section 3.7 prose lines (codesLeft with 1 and 0)", () => {
  it.each(["nl", "en"] as Lang[])("%s: the two special sentences stand in the ADR and in the dictionary", (lang) => {
    const text = readFileSync(ADR, "utf8");
    const line = text.split("\n").find((l) => l.startsWith("`second.codesLeft` with 1"));
    expect(line, "the codesLeft line in the ADR").toBeDefined();
    const quoted = [...(line as string).matchAll(/"([^"]+)"/g)].map((m) => m[1]);
    const d = dictionaries[lang].second;
    expect(quoted).toHaveLength(4); // with 1: NL, EN; with 0: NL, EN
    expect(d.codesOne).toBe(quoted[lang === "nl" ? 0 : 1]);
    expect(d.codesNone).toBe(quoted[lang === "nl" ? 2 : 3]);
  });
});

describe.each(SECTIONS)("ADR 0049 words parity (web), $name", ({ heading, client, notWeb }) => {
  const rows = parseWords(heading);

  it("parses the whole table (and fails on 0 rows)", () => {
    expect(rows.length).toBeGreaterThan(0);
    expect(rows.length).toBe(Object.keys(client).length + notWeb.length);
  });

  it("every row is a web string under test or named as not the web's, and none of ours is gone from the ADR", () => {
    for (const r of rows) expect(r.key in client || notWeb.includes(r.key), `unhandled Words row ${r.key}`).toBe(true);
    for (const key of [...Object.keys(client), ...notWeb]) expect(rows.some((r) => r.key === key), `row ${key} is gone from the ADR`).toBe(true);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every web string equals the table`, () => {
      for (const r of rows.filter((x) => x.key in client)) expect(client[r.key](dictionaries[lang]), `${lang} ${r.key}`).toBe(r[lang]);
    });
  }
});
