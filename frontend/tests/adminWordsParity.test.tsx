// ADR 0019 "Words" table: the web client copies every client-owned string verbatim (retro 019 E3). The test parses the
// table from the ADR file and FAILS (never skips) when the file is missing or yields no rows.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { dictionaries, type Dict } from "@/lib/i18n";
import type { Lang } from "@/lib/i18n";

const ADR = resolve(__dirname, "../../docs/adr/0019-multi-user-data.md");

interface Row {
  key: string;
  nl: string;
  en: string;
}

function parseWords(): Row[] {
  const text = readFileSync(ADR, "utf8"); // throws (test fails) when the file is missing
  const start = text.indexOf("### Words");
  expect(start, "Words section in the ADR").toBeGreaterThanOrEqual(0);
  const rows: Row[] = [];
  for (const line of text.slice(start).split("\n")) {
    if (!line.startsWith("|")) continue;
    const cells = line.split("|").slice(1, -1).map((c) => c.trim());
    if (cells.length !== 3 || cells[0] === "Key" || /^-+$/.test(cells[0])) continue;
    rows.push({ key: cells[0], nl: cells[1], en: cells[2] });
  }
  return rows;
}

const NAME = "{name}";
/** Template strings: the client function takes the name; the table has {name} placeholders. */
const sub = (s: string, name: string) => s.split(NAME).join(name);

/** Table key -> the web client's string (templates called with "Sam"; the expected side substitutes the same). */
const CLIENT: Record<string, (d: Dict) => string> = {
  "users.title": (d) => d.admin.users.title,
  "users.col.username": (d) => d.admin.users.col.username,
  "users.col.role": (d) => d.admin.users.col.role,
  "users.role.ADMIN": (d) => d.admin.users.role.ADMIN,
  "users.role.USER": (d) => d.admin.users.role.USER,
  "users.col.created": (d) => d.admin.users.col.created,
  "users.col.status": (d) => d.admin.users.col.status,
  "users.status.active": (d) => d.admin.users.status.active,
  "users.status.disabled": (d) => d.admin.users.status.disabled,
  "users.col.garmin": (d) => d.admin.users.col.garmin,
  "users.garmin.linked": (d) => d.admin.users.garmin.linked,
  "users.garmin.none": (d) => d.admin.users.garmin.none,
  "users.col.lastSync": (d) => d.admin.users.col.lastSync,
  "users.lastSync.never": (d) => d.admin.users.lastSyncNever,
  "users.badge.mustChange": (d) => d.admin.users.mustChangeBadge,
  "users.add.title": (d) => d.admin.users.add.title,
  "users.add.password": (d) => d.admin.users.add.password,
  "users.add.usernameHint": (d) => d.admin.users.add.usernameHint,
  "users.add.submit": (d) => d.admin.users.add.submit,
  "users.add.done": (d) => d.admin.users.add.done("Sam"),
  "users.disable": (d) => d.admin.users.disable,
  "users.enable": (d) => d.admin.users.enable,
  "users.disable.confirm": (d) => d.admin.users.disableConfirm("Sam"),
  "users.delete": (d) => d.admin.users.delete,
  "users.delete.confirm": (d) => d.admin.users.deleteConfirm("Sam"),
  "users.resetPassword": (d) => d.admin.users.resetPassword,
  "users.resetPassword.done": (d) => d.admin.users.resetPasswordDone("Sam"),
  "err.INVALID_USERNAME": (d) => d.admin.err.INVALID_USERNAME,
  "err.USERNAME_TAKEN": (d) => d.admin.err.USERNAME_TAKEN,
  "err.INVALID_USER": (d) => d.admin.err.INVALID_USER,
  "err.CANNOT_CHANGE_SELF": (d) => d.admin.err.CANNOT_CHANGE_SELF,
  "err.LAST_ADMIN": (d) => d.admin.err.LAST_ADMIN,
  "err.OWNER_PROTECTED": (d) => d.admin.err.OWNER_PROTECTED,
  "err.USER_NOT_FOUND": (d) => d.admin.err.USER_NOT_FOUND,
  "err.ADMIN_REQUIRED": (d) => d.admin.err.ADMIN_REQUIRED,
  "password.title": (d) => d.admin.password.title,
  "password.intro": (d) => d.admin.password.intro,
  "password.current": (d) => d.admin.password.current,
  "password.new": (d) => d.admin.password.new,
  "password.repeat": (d) => d.admin.password.repeat,
  "password.mismatch": (d) => d.admin.password.mismatch,
  "err.PASSWORD_UNCHANGED": (d) => d.admin.err.PASSWORD_UNCHANGED,
  "password.wrongInitial": (d) => d.admin.password.wrongInitial,
  "users.you": (d) => d.admin.users.extra.you,
  "users.col.actions": (d) => d.admin.users.extra.actions,
  "users.empty": (d) => d.admin.users.extra.empty,
  "common.cancel": (d) => d.admin.users.extra.cancel,
};

/** Rows that belong to another client or to the backend; listed so an unknown new row fails instead of passing silently. */
const NOT_WEB = new Set(["app.mustChange.logout", "sync.noKeyNonOwner"]); // app.mustChange.text removed by ADR 0021 R33

describe("ADR 0019 Words parity (web)", () => {
  const rows = parseWords();

  it("parses the whole table", () => {
    expect(rows.length).toBe(Object.keys(CLIENT).length + NOT_WEB.size);
  });

  it("every row is either a web string under test or explicitly not web", () => {
    for (const r of rows) expect(r.key in CLIENT || NOT_WEB.has(r.key), `unhandled Words row ${r.key}`).toBe(true);
    for (const key of Object.keys(CLIENT)) expect(rows.some((r) => r.key === key), `row ${key} is gone from the ADR`).toBe(true);
  });

  for (const lang of ["nl", "en"] as Lang[]) {
    it(`${lang}: every web string equals the table`, () => {
      for (const r of rows) {
        const get = CLIENT[r.key];
        if (!get) continue;
        expect(get(dictionaries[lang]), `${lang} ${r.key}`).toBe(sub(r[lang], "Sam"));
      }
    });
  }
});
