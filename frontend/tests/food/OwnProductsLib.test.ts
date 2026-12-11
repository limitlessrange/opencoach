// ADR 0022 F28: the pure side of own products: the local filter, the form's checks (F28.2), the body and the error words.
import { describe, expect, it } from "vitest";
import { ApiError, type FoodProduct } from "@/lib/api";
import { makeF } from "@/lib/foodWords";
import { dictionaries } from "@/lib/i18n";
import { emptyOwnForm, ownBody, ownError, ownFormOf, ownMatches, validateOwn } from "@/lib/ownProducts";

const nl = makeF(dictionaries.nl);
const p = (name: string, brand: string | null = null, id = 1): FoodProduct => ({ code: `own:${id}`, name, brand, per100: { kcal: 100, proteinG: null, carbsG: null, fatG: null }, servingG: null, servingLabel: null, unit: "g", source: "OWN", ownProductId: id });
const form = (over = {}) => emptyOwnForm({ name: "Brood", kcal: "250", ...over });

describe("ownMatches (F28.6a)", () => {
  const list = [p("Crème fraîche", "Bio", 1), p("Speltbrood", null, 2), p("Granola", "Zus & zo", 3), p("Brood 2", null, 4), p("Brood 3", null, 5), p("Brood 4", null, 6), p("Brood 5", null, 7), p("Brood 6", null, 8)];
  it("needs two code points after trimming", () => {
    expect(ownMatches(list, "s")).toEqual([]);
    expect(ownMatches(list, " s ")).toEqual([]);
    expect(ownMatches(list, "sp").map((x) => x.name)).toEqual(["Speltbrood"]);
  });
  it("ignores case and accents, and matches the brand too", () => {
    expect(ownMatches(list, "CREME").map((x) => x.name)).toEqual(["Crème fraîche"]);
    expect(ownMatches(list, "fraiche")).toHaveLength(1);
    expect(ownMatches(list, "zus").map((x) => x.name)).toEqual(["Granola"]);
  });
  it("returns at most five, in the given order", () => {
    expect(ownMatches(list, "brood").map((x) => x.name)).toEqual(["Speltbrood", "Brood 2", "Brood 3", "Brood 4", "Brood 5"]);
  });
});

describe("validateOwn (F28.2)", () => {
  it("kcal alone is enough, and a blank brand and barcode mean none", () => {
    expect(validateOwn(form())).toEqual({});
    expect(ownBody(form())).toEqual({ name: "Brood", brand: null, barcode: null, unit: "g", per100: { kcal: 250, proteinG: null, carbsG: null, fatG: null, alcoholG: null } });
  });
  it("name: not blank, at most 120, no control characters", () => {
    expect(validateOwn(form({ name: "  " })).name).toBe(true);
    expect(validateOwn(form({ name: "x".repeat(121) })).name).toBe(true);
    expect(validateOwn(form({ name: "x".repeat(120) })).name).toBeUndefined();
    expect(validateOwn(form({ name: "a\u0007b" })).name).toBe(true);
  });
  it("brand: at most 120; barcode: 6 to 14 digits", () => {
    expect(validateOwn(form({ brand: "x".repeat(121) })).brand).toBe(true);
    for (const ok of ["123456", "12345678901234"]) expect(validateOwn(form({ barcode: ok })).barcode).toBeUndefined();
    for (const bad of ["12345", "123456789012345", "12a456", "1234 567"]) expect(validateOwn(form({ barcode: bad })).barcode).toBe(true);
  });
  it("kcal is required and 0 to 900; the four macros are empty or 0 to 100", () => {
    expect(validateOwn(form({ kcal: "" })).kcal).toBe(true);
    expect(validateOwn(form({ kcal: "901" })).kcal).toBe(true);
    expect(validateOwn(form({ kcal: "0" })).kcal).toBeUndefined();
    for (const k of ["protein", "carbs", "fat", "alcohol"] as const) {
      expect(validateOwn(form({ [k]: "100,1" }))[k]).toBe(true);
      expect(validateOwn(form({ [k]: "-1" }))[k]).toBe(true);
    }
  });
  it("the label balance includes alcohol (field macros)", () => {
    // a pils per 100 ml: 43 kcal, protein 0.5, carbs 3.6, alcohol 3.9
    expect(validateOwn(form({ kcal: "43", protein: "0.5", carbs: "3.6", fat: "0", alcohol: "3.9" }))).toEqual({});
    expect(validateOwn(form({ kcal: "43", protein: "0.5", carbs: "3.6", fat: "0" })).macros).toBe(true);
    expect(validateOwn(form({ kcal: "100", protein: "30", carbs: "30", fat: "30" })).macros).toBe(true);
  });
});

describe("the form and the words", () => {
  it("opening a product for change fills the form; own:<id> is not a barcode", () => {
    const own = { ...p("Granola", "Zus", 8), code: "8712345678906", per100: { kcal: 450, proteinG: 10, carbsG: null, fatG: 15.5, alcoholG: null } };
    expect(ownFormOf(own)).toMatchObject({ name: "Granola", brand: "Zus", barcode: "8712345678906", unit: "g", kcal: "450", protein: "10", carbs: "", fat: expect.stringMatching(/^15[,.]5$/) });
    expect(ownFormOf(p("Brood")).barcode).toBe("");
  });
  it("maps the server's errors to the words of F28.6c", () => {
    const e = (status: number, code: string, field: string | null = null) => new ApiError("x", status, code, null, field);
    expect(ownError(e(400, "INVALID_NUTRITION", "kcal"), nl).fields.kcal).toBe("Tussen 0 en 900 kcal per 100 g of ml.");
    expect(ownError(e(400, "INVALID_NUTRITION", "alcohol"), nl).fields.alcohol).toBe("Tussen 0 en 100 g per 100 g of ml.");
    expect(ownError(e(400, "INVALID_NUTRITION", "brand"), nl).fields.brand).toBe("Hoogstens 120 tekens.");
    expect(ownError(e(400, "INVALID_NUTRITION", "amount"), nl).general).toBe("Dit klopt niet helemaal. Kijk de waarden na.");
    expect(ownError(e(409, "BARCODE_TAKEN"), nl).fields.barcode).toBe("Je hebt al een eigen product met deze barcode.");
    expect(ownError(e(409, "OWN_PRODUCT_LIMIT"), nl).general).toBe("Je hebt al 200 eigen producten. Verwijder er eerst een.");
    expect(ownError(e(404, "OWN_PRODUCT_NOT_FOUND"), nl)).toMatchObject({ gone: true, general: "Dit product staat niet meer bij je eigen producten." });
    expect(ownError(new Error("down"), nl).general).toBe("Niet opgeslagen");
  });
});
