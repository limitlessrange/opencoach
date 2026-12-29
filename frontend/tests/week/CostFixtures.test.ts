// ADR 0043 section 5: every file of docs/adr/0043-fixtures decodes STRICTLY into the types of lib/api.ts: exactly the contract's keys
// (no missing, no extra), the right JSON types and the enum values, so a server change that adds or renames a key fails here.
import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import type { CoachConnection, CoachCost, CoachEstimateInput } from "@/lib/api";

const DIR = resolve(__dirname, "../../../docs/adr/0043-fixtures");
const read = (name: string): unknown => JSON.parse(readFileSync(resolve(DIR, name), "utf8"));

type Kind = "string" | "number" | "boolean" | "string?" | "number?" | "boolean?" | "int?";
const keysOf = (o: unknown, label: string): string[] => {
  expect(o, label).toBeTypeOf("object");
  expect(o, label).not.toBeNull();
  return Object.keys(o as object).sort();
};
function shape(o: unknown, spec: Record<string, Kind>, label: string): void {
  expect(keysOf(o, label), `${label}: keys`).toEqual(Object.keys(spec).sort());
  for (const [k, kind] of Object.entries(spec)) {
    const v = (o as Record<string, unknown>)[k];
    const nullable = kind.endsWith("?");
    if (v === null) {
      expect(nullable, `${label}.${k} is null`).toBe(true);
      continue;
    }
    const base = kind.replace("?", "");
    expect(typeof v, `${label}.${k}`).toBe(base === "int" ? "number" : base);
    if (base === "int") expect(Number.isInteger(v), `${label}.${k} is a whole number`).toBe(true);
  }
}

const COST: Record<string, Kind> = {
  basis: "string", state: "string", eurPerMonth: "number?", days: "int?", calls: "int?", priceSource: "string?",
  inputUsdPerMillion: "number?", outputUsdPerMillion: "number?", pricesAsOf: "string", usdToEur: "number",
};
const CONNECTION: Record<string, Kind> = {
  provider: "string", baseUrl: "string?", model: "string?", fallbackModel: "string?", providerName: "string?", apiKeySet: "boolean",
  structuredOutput: "boolean", managedBy: "string?",
};

function decodeCost(c: unknown, label: string): CoachCost {
  const { nextPrice, ...rest } = c as Record<string, unknown>;
  expect(Object.keys(c as object), `${label}: nextPrice is always there`).toContain("nextPrice");
  shape(rest, COST, label);
  if (nextPrice !== null) shape(nextPrice, { from: "string", eurPerMonth: "number" }, `${label}.nextPrice`);
  const cost = c as CoachCost;
  expect(["MEASURED", "ESTIMATE"]).toContain(cost.basis);
  expect(["PRICED", "LOCAL", "UNKNOWN_PRICE"]).toContain(cost.state);
  if (cost.priceSource !== null) expect(["USER", "ENV", "TABLE"]).toContain(cost.priceSource);
  expect(cost.pricesAsOf).toMatch(/^\d{4}-\d{2}-\d{2}$/);
  // the invariants of section 5
  expect(cost.eurPerMonth === null, `${label}: eurPerMonth is null only for UNKNOWN_PRICE`).toBe(cost.state === "UNKNOWN_PRICE");
  if (cost.state === "LOCAL") expect(cost.eurPerMonth).toBe(0);
  expect(cost.days === null, `${label}: days only when MEASURED`).toBe(cost.basis !== "MEASURED");
  expect(cost.calls === null, `${label}: calls only when MEASURED`).toBe(cost.basis !== "MEASURED");
  if (cost.state !== "PRICED") expect(cost.priceSource).toBeNull();
  return cost;
}

function decodeConnection(c: unknown, label: string): CoachConnection {
  const o = c as Record<string, unknown>;
  const { lastCheck, price, cost, ...rest } = o;
  shape(rest, CONNECTION, label);
  expect(Object.keys(o).sort(), `${label}: keys`).toEqual([...Object.keys(CONNECTION), "lastCheck", "price", "cost"].sort());
  if (lastCheck !== null) shape(lastCheck, { ok: "boolean", at: "string?", errorCode: "string?" }, `${label}.lastCheck`);
  if (price !== null) shape(price, { inputUsdPerMillion: "number", outputUsdPerMillion: "number" }, `${label}.price`);
  if (cost !== null) decodeCost(cost, `${label}.cost`);
  expect(cost === null, `${label}: cost is null only when unlinked`).toBe(o.provider === "none");
  return c as CoachConnection;
}

describe("ADR 0043 fixtures decode strictly", () => {
  const files = readdirSync(DIR).filter((f) => f.endsWith(".json")).sort();
  it("has the nine files of section 5", () => {
    expect(files).toEqual([
      "connection-estimate.json", "connection-local.json", "connection-measured-first-day.json", "connection-measured.json",
      "connection-price-rise.json", "connection-unknown-price.json", "connection-unlinked.json", "estimate-request.json", "estimate-response.json",
    ]);
  });
  for (const f of files.filter((n) => n.startsWith("connection-"))) it(`${f} is a CoachConnection`, () => void decodeConnection(read(f), f));

  it("estimate-request.json is a CoachEstimateInput and estimate-response.json is {cost}", () => {
    shape(read("estimate-request.json"), { baseUrl: "string?", model: "string?", inputUsdPerMillion: "number?", outputUsdPerMillion: "number?" }, "request");
    const req = read("estimate-request.json") as CoachEstimateInput;
    expect(req.model).toBe("gemini-3.1-flash-lite");
    const res = read("estimate-response.json") as { cost: unknown };
    expect(keysOf(res, "response")).toEqual(["cost"]);
    expect(decodeCost(res.cost, "response.cost").basis).toBe("ESTIMATE");
  });

  it("the four states are all there", () => {
    const by = (f: string) => decodeConnection(read(f), f).cost as CoachCost;
    expect([by("connection-measured.json").state, by("connection-measured.json").days]).toEqual(["PRICED", 18]);
    expect(by("connection-measured-first-day.json").days).toBe(1);
    expect(by("connection-estimate.json")).toMatchObject({ basis: "ESTIMATE", priceSource: "USER" });
    expect(by("connection-unknown-price.json").state).toBe("UNKNOWN_PRICE");
    expect(by("connection-local.json")).toMatchObject({ state: "LOCAL", eurPerMonth: 0, days: 10 });
  });
});
