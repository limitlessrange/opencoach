import { beforeEach, describe, expect, it } from "vitest";
import { setActiveLang } from "@/lib/i18n";
import { emptyForm } from "@/components/food/NutritionFields";
import { amountBaseOf, followAmount, type AmountBase } from "@/components/food/portionForm";

beforeEach(() => setActiveLang("nl"));

// Issue 26: "als ik iets aanpas in grammen, rekent hij niet opnieuw". An estimated item and an own entry scale kcal and macros with a typed amount.
const rice: AmountBase = { amount: 150, unit: "g", kcal: 195, protein: 4, carbs: 42, fat: 0.6, alcohol: null };
const form = emptyForm({ name: "Rijst", amount: "150", unit: "g", kcal: "195", protein: "4", carbs: "42", fat: "0,6" });
const nutrition = (f: typeof form) => [f.kcal, f.protein, f.carbs, f.fat, f.alcohol];

describe("followAmount (issue 26)", () => {
  it("scales kcal and macros with the typed amount, always from the base", () => {
    expect(nutrition(followAmount({ ...form, amount: "300" }, rice))).toEqual(["390", "8", "84", "1,2", ""]);
    expect(nutrition(followAmount({ ...form, amount: "75" }, rice))).toEqual(["97,5", "2", "21", "0,3", ""]);
    expect(nutrition(followAmount({ ...form, amount: "150" }, rice))).toEqual(["195", "4", "42", "0,6", ""]);
  });

  it("leaves the fields while the amount is not a number above 0, for another unit and without a base", () => {
    const typed = { ...form, amount: "300", kcal: "390" };
    expect(followAmount({ ...typed, amount: "" }, rice)).toEqual({ ...typed, amount: "" });
    expect(followAmount({ ...typed, amount: "0" }, rice)).toEqual({ ...typed, amount: "0" });
    expect(followAmount({ ...typed, unit: "serving", amount: "1" }, rice).kcal).toBe("390");
    expect(followAmount({ ...typed, amount: "75" }, null).kcal).toBe("390");
  });

  it("keeps an unknown macro unknown", () => {
    expect(followAmount({ ...form, fat: "", amount: "300" }, { ...rice, fat: null }).fat).toBe("");
  });

  it("scales typed nutrition from the amount it was typed at", () => {
    const base = amountBaseOf({ ...form, kcal: "250" });
    expect(base).toEqual({ amount: 150, unit: "g", kcal: 250, protein: 4, carbs: 42, fat: 0.6, alcohol: null });
    expect(followAmount({ ...form, kcal: "250", amount: "300" }, base).kcal).toBe("500");
    expect(amountBaseOf({ ...form, amount: "" })).toBeNull();
  });

  it("keeps the unrounded value of a field that only shows rounded when another field is typed", () => {
    const small = followAmount({ ...form, amount: "7" }, rice);
    expect(small.fat).toBe("0");
    const base = amountBaseOf({ ...small, kcal: "10" }, rice);
    expect(nutrition(followAmount({ ...small, kcal: "10", amount: "150" }, base))).toEqual(["214,3", "4", "42", "0,6", ""]);
  });
});
