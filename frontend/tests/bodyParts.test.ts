import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { PARTS, partName } from "@/components/body/body-parts";
import { BODY_PARTS, bodyPart, partLabel, partPhrase } from "@/lib/bodyParts";

const json = JSON.parse(readFileSync(join(__dirname, "../../docs/adr/0009-body-parts.json"), "utf8")) as {
  parts: { id: string; region: string; side: "left" | "right" | null; name: string }[];
};

describe("lib/bodyParts", () => {
  it("covers all 70 catalogue ids, in order, with the JSON's names and regions", () => {
    expect(BODY_PARTS).toHaveLength(70);
    expect(BODY_PARTS.map((p) => p.id)).toEqual(json.parts.map((p) => p.id));
    expect(BODY_PARTS).toEqual(json.parts.map(({ id, region, side, name }) => ({ id, region, side, name })));
  });
  it("agrees with the body map's names for all 70 ids (one wording for the home and the picker)", () => {
    expect(PARTS).toHaveLength(70);
    for (const { id, name } of BODY_PARTS) {
      const mapName = partName(id);
      expect(name.replace(/\s*\([^)]*\)/g, ""), id).toBe(mapName);
      expect(partPhrase(id), id).toBe(mapName.charAt(0).toLowerCase() + mapName.slice(1));
    }
  });
  it("looks a part up and words it for a sentence", () => {
    expect(bodyPart("lower-back")).toMatchObject({ region: "back", name: "Lower back" });
    expect(partPhrase("lower-back")).toBe("lower back");
    expect(partLabel("lower-back")).toBe("Lower back");
  });
  it("drops the anatomical alias in running text and words an unknown id", () => {
    expect(partPhrase("gastrocnemius-left")).toBe("left upper calf");
    expect(partPhrase("not-a-part")).toBe("not a part");
  });
});
