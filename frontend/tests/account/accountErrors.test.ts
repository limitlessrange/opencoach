// ADR 0049 rules 2 and 5, section 1.3 and fixtures/account.json: every refusal reads by `code` before the status, to its word.
import { beforeEach, describe, expect, it } from "vitest";
import { accountErrorText } from "@/lib/account";
import { ApiError } from "@/lib/api";
import { dictionaries, setActiveLang, type Dict } from "@/lib/i18n";
import { fixture } from "./helpers";

const nl = () => dictionaries.nl;
beforeEach(() => setActiveLang("nl"));

/** Fixture word -> the dictionary string (`account.tooMany` is filled with the minutes the refusal's Retry-After says). */
const word = (key: string, d: Dict, retryAfter: number | null): string => {
  const t = d.account;
  const table: Record<string, string> = {
    "account.wrongPassword": t.wrongPassword,
    "account.tooMany": t.tooMany.replace("{n}", String(Math.ceil((retryAfter ?? 0) / 60))),
    "err.EXPORT_LIMIT": t.err.EXPORT_LIMIT,
    "err.EXPORT_BUSY": t.err.EXPORT_BUSY,
    "export.failed": t.export.failed,
    "delete.owner": t.delete.owner,
    "delete.lastAdmin": t.delete.lastAdmin,
    "demo.readOnly": d.auth.demo.readOnly,
    "account.oldServer": t.oldServer,
    "account.failed": t.failed,
  };
  expect(key in table, `fixture word ${key} is mapped`).toBe(true);
  return table[key];
};

describe("accountErrorText over the ADR fixture", () => {
  it("the fixture has every refusal of the contract", () => {
    expect(fixture.refusals.length).toBe(10);
  });
  for (const r of fixture.refusals) {
    it(`${r.status} ${r.code ?? "(no code)"} reads as ${r.word}`, () => {
      const e = new ApiError("x", r.status, r.code, r.retryAfter);
      expect(accountErrorText(e, nl().account)).toBe(word(r.word, nl(), r.retryAfter));
    });
  }

  it("a 429 is read by its code: the download limit is not the password limit, whatever the status says", () => {
    expect(accountErrorText(new ApiError("x", 429, "EXPORT_LIMIT", 43200), nl().account)).toBe(nl().account.err.EXPORT_LIMIT);
    expect(accountErrorText(new ApiError("x", 429, "TOO_MANY_ATTEMPTS", 540), nl().account)).toBe("Te veel pogingen. Probeer het over 9 minuten opnieuw.");
  });
  it("a 409 is read by its code: busy, owner and last admin are three sentences", () => {
    const texts = ["EXPORT_BUSY", "OWNER_PROTECTED", "LAST_ADMIN"].map((c) => accountErrorText(new ApiError("x", 409, c), nl().account));
    expect(new Set(texts).size).toBe(3);
  });
  it("a minute or less says the singular; the time is rounded up", () => {
    expect(accountErrorText(new ApiError("x", 429, "TOO_MANY_ATTEMPTS", 30), nl().account)).toBe(nl().account.tooManyOne);
    expect(accountErrorText(new ApiError("x", 429, "TOO_MANY_ATTEMPTS", 61), nl().account)).toBe("Te veel pogingen. Probeer het over 2 minuten opnieuw.");
  });
  it("a limit without a usable Retry-After does not invent a time", () => {
    expect(accountErrorText(new ApiError("x", 429, "TOO_MANY_ATTEMPTS", null), nl().account)).toBe(nl().account.failed);
  });
  it("no answer at all is the unreachable line; a 502 too", () => {
    expect(accountErrorText(new ApiError("x", null), nl().account)).toBe(nl().account.unreachable);
    expect(accountErrorText(new ApiError("x", 502), nl().account)).toBe(nl().account.unreachable);
  });
  it("a 404 with a code is not an older server (login off answers AUTH_DISABLED)", () => {
    expect(accountErrorText(new ApiError("x", 404, "AUTH_DISABLED"), nl().account)).toBe(nl().account.failed);
  });
  it("English reads the same table", () => {
    expect(accountErrorText(new ApiError("x", 404), dictionaries.en.account)).toBe("Your server does not know this yet. Update it first.");
  });
});
