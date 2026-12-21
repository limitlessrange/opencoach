import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import { ZOOM_MAX_H, ZOOM_MAX_W, zoomScale } from "@/components/body/BodyMap";
import { visibleTargetDiameters } from "@/components/body/body-geometry";
import { MUSCLES, PARTS, SHAPES, WINDOWS, ZOOM_REGIONS, regionById } from "@/components/body/body-parts";

/** ADR 0009 §1 catalogue, in its order: docs/adr/0009-body-parts.json. */
const ADR_JSON = join(__dirname, "../../../docs/adr/0009-body-parts.json");
const ADR_IDS: string[] = (JSON.parse(readFileSync(ADR_JSON, "utf8")) as { parts: { id: string }[] }).parts.map((p) => p.id);

const ids = PARTS.map((p) => p.id);

describe("body map catalogue", () => {
  it("is exactly the ADR 0009 catalogue, in its order", () => {
    expect(ids).toEqual(ADR_IDS);
    expect(ids.length).toBe(70);
  });

  it("has unique ids", () => {
    expect(new Set(ids).size).toBe(ids.length);
    expect(new Set(MUSCLES.map((m) => m.key)).size).toBe(MUSCLES.length);
  });

  it("has a left and a right for every non-midline muscle, named by side", () => {
    for (const m of MUSCLES) {
      if (m.single) {
        expect(ids).toContain(m.key);
        continue;
      }
      expect(ids).toContain(`${m.key}-left`);
      expect(ids).toContain(`${m.key}-right`);
    }
    expect(MUSCLES.filter((m) => m.single).map((m) => m.key)).toEqual(["neck-front", "neck-back", "abs", "lower-back"]);
    expect(PARTS.find((p) => p.id === "front-deltoid-left")?.name).toBe("Left front shoulder");
    expect(PARTS.find((p) => p.id === "it-band-right")?.name).toBe("Right IT band");
  });

  it("draws every id, in its own view, and draws nothing that is not in the catalogue", () => {
    for (const p of PARTS) expect(SHAPES.some((s) => s.id === p.id && s.view === p.view), p.id).toBe(true);
    expect(new Set(SHAPES.map((s) => s.id))).toEqual(new Set(ids));
  });

  it("draws the athlete's right on the viewer's left in front, and the other way round in back", () => {
    const x = (id: string, view: string) => SHAPES.find((s) => s.id === id && s.view === view)!.box.x;
    expect(x("biceps-right", "front")).toBeLessThan(100);
    expect(x("biceps-left", "front")).toBeGreaterThan(100);
    expect(x("triceps-left", "back")).toBeLessThan(100);
    expect(x("triceps-right", "back")).toBeGreaterThan(100);
  });

  it("puts every id in exactly one zoom window of its own view", () => {
    for (const p of PARTS) {
      const r = regionById(p.window);
      expect(r, p.id).toBeDefined();
      expect(r!.parts).toContain(p.id);
      expect(r!.view).toBe(p.view);
      expect(ZOOM_REGIONS.filter((z) => z.view === p.view && z.parts.includes(p.id)).length, p.id).toBe(1);
    }
    for (const r of ZOOM_REGIONS) {
      expect(WINDOWS.some((w) => w.key === r.key)).toBe(true);
      expect(r.parts.length).toBeGreaterThan(0);
    }
  });

  it("gives every part in a zoom window a target of at least 44 px at phone width", () => {
    const small: string[] = [];
    const byView = {
      front: visibleTargetDiameters(SHAPES.filter((s) => s.view === "front").map((s) => ({ key: s.id, poly: s.poly })), 0.25),
      back: visibleTargetDiameters(SHAPES.filter((s) => s.view === "back").map((s) => ({ key: s.id, poly: s.poly })), 0.25),
    };
    for (const r of ZOOM_REGIONS) {
      const scale = zoomScale(r);
      for (const id of r.parts) {
        const px = (byView[r.view].get(id) ?? 0) * scale;
        if (px < 44) small.push(`${r.id} ${id} ${px.toFixed(1)} px`);
      }
    }
    expect(ZOOM_MAX_W).toBe(328); // 360 px minus the 16 px gutters
    expect(ZOOM_MAX_H).toBe(560);
    expect(small).toEqual([]);
  }, 20000);
});

