// ADR 0049 section 3.5: the QR encoder against docs/adr/0049-fixtures/qr.json: the matrix of the example link, and the checksum of the longest link.
import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { qrMatrix, qrPath, QR_MAX_BYTES } from "@/lib/qr";

const fixture = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0049-fixtures/qr.json"), "utf8")) as {
  size: number;
  matrix: { text: string; rows: string[] };
  longest: { text: string; bytes: number; sha256: string };
};
const rows = (m: boolean[][]) => m.map((r) => r.map((on) => (on ? "1" : "0")).join(""));

describe("qrMatrix", () => {
  it("draws the example link exactly as the fixture (41 rows, 1 = dark)", () => {
    const m = qrMatrix(fixture.matrix.text);
    expect(m).toHaveLength(fixture.size);
    expect(rows(m)).toEqual(fixture.matrix.rows);
  });

  it("the longest link (122 bytes) has the fixture's checksum", () => {
    expect(new TextEncoder().encode(fixture.longest.text).length).toBe(fixture.longest.bytes);
    const sum = createHash("sha256").update(rows(qrMatrix(fixture.longest.text)).join("")).digest("hex");
    expect(sum).toBe(fixture.longest.sha256);
  });

  it("134 bytes still fit, 135 throw", () => {
    expect(QR_MAX_BYTES).toBe(134);
    expect(() => qrMatrix("a".repeat(134))).not.toThrow();
    expect(() => qrMatrix("a".repeat(135))).toThrow();
  });

  it("counts bytes, not characters: 68 two-byte letters are 136 bytes and throw", () => {
    expect(() => qrMatrix("é".repeat(68))).toThrow();
    expect(() => qrMatrix("é".repeat(67))).not.toThrow();
  });
});

describe("qrPath", () => {
  it("one square per dark module, moved in by the border of 4 modules", () => {
    const path = qrPath([[true, false], [false, true]]);
    expect(path).toBe("M4 4h1v1h-1zM5 5h1v1h-1z");
  });
});
