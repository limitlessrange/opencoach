import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { momentRelaxed, momentStress } from "../fixtures/journal";
import { setActiveLang } from "@/lib/i18n";
import { JOURNAL_GROUPS, JOURNAL_ITEMS, itemInfo } from "@/lib/journal";

const spec = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0010-journal-items.json"), "utf8")) as {
  groups: { id: string; name: string }[];
  items: { id: string; group: string; name: string; bodyParts: boolean }[];
  momentLabelOptions: Record<string, string[]>;
};

describe("journal catalogue (ADR 0010 section 1)", () => {
  it("matches docs/adr/0010-journal-items.json in order, group, name and body-part capability", () => {
    expect(JOURNAL_GROUPS).toEqual(spec.groups);
    expect(JOURNAL_ITEMS.map(({ id, group, name, bodyParts }) => ({ id, group, name, bodyParts }))).toEqual(spec.items);
  });
  it("momentLabelOptions in the JSON name only catalogue items, and the label fixtures use exactly them", () => {
    const ids = new Set(JOURNAL_ITEMS.map((i) => i.id));
    for (const options of Object.values(spec.momentLabelOptions)) for (const id of options) expect(ids.has(id as never)).toBe(true);
    expect(momentRelaxed.labelOptions).toEqual(spec.momentLabelOptions.RELAXED);
    expect(momentStress.labelOptions).toEqual(spec.momentLabelOptions.STRESSFUL);
  });
  it("every item and group of the JSON has a label in both languages (ids unchanged, labels from the dictionaries)", () => {
    for (const lang of ["nl", "en"] as const) {
      setActiveLang(lang);
      for (const g of spec.groups) expect(JOURNAL_GROUPS.find((x) => x.id === g.id)?.name, `${lang} group ${g.id}`).toBeTruthy();
      for (const i of spec.items) {
        const info = itemInfo(i.id);
        expect(info.name, `${lang} name ${i.id}`).toBeTruthy();
        expect(info.name, `${lang} name ${i.id} is not the raw id`).not.toBe(i.id);
        expect(info.inline, `${lang} inline ${i.id}`).toBeTruthy();
        expect(info.inline, `${lang} inline ${i.id} is not the raw id`).not.toBe(i.id);
      }
    }
    setActiveLang("nl");
    expect(itemInfo("SAUNA").name).toBe("Sauna");
    expect(itemInfo("STRETCHING").name).toBe("Stretchen of mobiliteit");
  });
  it("falls back to a readable name for an id from a newer backend", () => {
    expect(itemInfo("DEEP_TISSUE").name).toBe("Deep tissue");
  });
});
