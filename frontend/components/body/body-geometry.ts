/*
 * Pure geometry for the body map: smooth closed outlines (Catmull-Rom through hand-placed points, as cubic Béziers),
 * fibre hints between a muscle's two edges, bounding boxes, and a measure of how big a finger target really is
 * (largest circle inside the part of a shape that is not covered by shapes drawn after it). No React, no DOM.
 */

export type Pt = readonly [number, number];

const f = (n: number) => Math.round(n * 10) / 10;

/** Closed smooth path through `pts` (centripetal-free, uniform Catmull-Rom; tension 1/6). */
export function closedPath(pts: readonly Pt[]): string {
  const n = pts.length;
  const p = (i: number) => pts[(i + n) % n];
  let d = `M${f(p(0)[0])},${f(p(0)[1])}`;
  for (let i = 0; i < n; i++) {
    const [p0, p1, p2, p3] = [p(i - 1), p(i), p(i + 1), p(i + 2)];
    const c1: Pt = [p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6];
    const c2: Pt = [p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6];
    d += ` C${f(c1[0])},${f(c1[1])} ${f(c2[0])},${f(c2[1])} ${f(p2[0])},${f(p2[1])}`;
  }
  return d + " Z";
}

/** Open smooth path through `pts` (end points repeated as their own neighbours). */
function openPath(pts: readonly Pt[]): string {
  const n = pts.length;
  if (n < 2) return "";
  const p = (i: number) => pts[Math.max(0, Math.min(n - 1, i))];
  let d = `M${f(p(0)[0])},${f(p(0)[1])}`;
  for (let i = 0; i < n - 1; i++) {
    const [p0, p1, p2, p3] = [p(i - 1), p(i), p(i + 1), p(i + 2)];
    const c1: Pt = [p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6];
    const c2: Pt = [p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6];
    d += ` C${f(c1[0])},${f(c1[1])} ${f(c2[0])},${f(c2[1])} ${f(p2[0])},${f(p2[1])}`;
  }
  return d;
}

/** The closed curve as a dense polygon (8 samples per Bézier), for hit testing in tests. */
export function closedPolygon(pts: readonly Pt[], steps = 8): Pt[] {
  const n = pts.length;
  const p = (i: number) => pts[(i + n) % n];
  const out: Pt[] = [];
  for (let i = 0; i < n; i++) {
    const [p0, p1, p2, p3] = [p(i - 1), p(i), p(i + 1), p(i + 2)];
    const c1: Pt = [p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6];
    const c2: Pt = [p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6];
    for (let s = 0; s < steps; s++) {
      const t = s / steps;
      const u = 1 - t;
      out.push([
        u * u * u * p1[0] + 3 * u * u * t * c1[0] + 3 * u * t * t * c2[0] + t * t * t * p2[0],
        u * u * u * p1[1] + 3 * u * u * t * c1[1] + 3 * u * t * t * c2[1] + t * t * t * p2[1],
      ]);
    }
  }
  return out;
}

const lerp = (a: Pt, b: Pt, t: number): Pt => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];

/** Point at fraction `s` (0..1) of a polyline's length. */
export function along(line: readonly Pt[], s: number): Pt {
  const lens = line.slice(1).map((q, i) => Math.hypot(q[0] - line[i][0], q[1] - line[i][1]));
  let rest = lens.reduce((a, b) => a + b, 0) * s;
  for (let i = 0; i < lens.length; i++) {
    if (rest <= lens[i] || i === lens.length - 1) return lerp(line[i], line[i + 1], lens[i] ? Math.min(1, rest / lens[i]) : 0);
    rest -= lens[i];
  }
  return line[line.length - 1];
}

/**
 * Fibre hints. "along": curves between edge a and edge b (origin to insertion), the way spindle and fan muscles run.
 * "across": short rungs from a to b, for muscles whose fibres cross the shape (obliques, rotator cuff).
 * Ends are pulled in so a fibre never touches the outline.
 */
export function fibres(a: readonly Pt[], b: readonly Pt[], count: number, mode: "along" | "across"): string[] {
  const out: string[] = [];
  for (let k = 1; k <= count; k++) {
    const t = k / (count + 1);
    if (mode === "along") {
      const mid = a.map((p, i) => lerp(p, b[i], t));
      const line = [lerp(mid[0], mid[1], 0.3), ...mid.slice(1, -1), lerp(mid[mid.length - 1], mid[mid.length - 2], 0.3)];
      out.push(openPath(line));
    } else {
      const p = along(a, t);
      const q = along(b, t);
      out.push(openPath([lerp(p, q, 0.18), lerp(p, q, 0.82)]));
    }
  }
  return out;
}

export interface Box {
  x: number;
  y: number;
  w: number;
  h: number;
}

export function bbox(pts: readonly Pt[]): Box {
  const xs = pts.map((p) => p[0]);
  const ys = pts.map((p) => p[1]);
  const x = Math.min(...xs);
  const y = Math.min(...ys);
  return { x, y, w: Math.max(...xs) - x, h: Math.max(...ys) - y };
}

export function union(boxes: readonly Box[], pad = 0): Box {
  const x = Math.min(...boxes.map((b) => b.x)) - pad;
  const y = Math.min(...boxes.map((b) => b.y)) - pad;
  const r = Math.max(...boxes.map((b) => b.x + b.w)) + pad;
  const btm = Math.max(...boxes.map((b) => b.y + b.h)) + pad;
  return { x, y, w: r - x, h: btm - y };
}

export function inside(poly: readonly Pt[], x: number, y: number): boolean {
  let c = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const [xi, yi] = poly[i];
    const [xj, yj] = poly[j];
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) c = !c;
  }
  return c;
}

/**
 * Diameter (in drawing units) of the largest circle that fits in the visible part of each shape: the part not covered
 * by a shape drawn later (paint order). Grid of `res` units plus a two-pass chamfer distance. Used to prove the
 * zoomed targets are at least 44 px, which a bounding box would overstate for slanted or overlapped shapes.
 */
export function visibleTargetDiameters(shapes: readonly { key: string; poly: readonly Pt[] }[], res = 0.25): Map<string, number> {
  const box = union(shapes.map((s) => bbox(s.poly)), 2);
  const cols = Math.ceil(box.w / res);
  const rows = Math.ceil(box.h / res);
  const owner = new Int32Array(cols * rows).fill(-1);
  const boxes = shapes.map((s) => bbox(s.poly));
  for (let r = 0; r < rows; r++) {
    const y = box.y + (r + 0.5) * res;
    for (let c = 0; c < cols; c++) {
      const x = box.x + (c + 0.5) * res;
      for (let i = shapes.length - 1; i >= 0; i--) {
        const b = boxes[i];
        if (x < b.x || x > b.x + b.w || y < b.y || y > b.y + b.h) continue;
        if (inside(shapes[i].poly, x, y)) {
          owner[r * cols + c] = i;
          break;
        }
      }
    }
  }
  const out = new Map<string, number>();
  const INF = 1e9;
  const D = Math.SQRT2;
  shapes.forEach((s, i) => {
    // Distance (in cells) from each cell of shape i to the nearest cell that is not shape i, inside its own box.
    const b = boxes[i];
    const c0 = Math.max(0, Math.floor((b.x - box.x) / res) - 1);
    const r0 = Math.max(0, Math.floor((b.y - box.y) / res) - 1);
    const c1 = Math.min(cols - 1, Math.ceil((b.x + b.w - box.x) / res) + 1);
    const r1 = Math.min(rows - 1, Math.ceil((b.y + b.h - box.y) / res) + 1);
    const w = c1 - c0 + 1;
    const h = r1 - r0 + 1;
    const d = new Float64Array(w * h);
    for (let r = 0; r < h; r++) for (let c = 0; c < w; c++) d[r * w + c] = owner[(r + r0) * cols + c + c0] === i ? INF : 0;
    for (let r = 0; r < h; r++)
      for (let c = 0; c < w; c++) {
        const k = r * w + c;
        if (!d[k]) continue;
        let m = d[k];
        if (c > 0) m = Math.min(m, d[k - 1] + 1);
        if (r > 0) m = Math.min(m, d[k - w] + 1);
        if (r > 0 && c > 0) m = Math.min(m, d[k - w - 1] + D);
        if (r > 0 && c < w - 1) m = Math.min(m, d[k - w + 1] + D);
        d[k] = c === 0 || r === 0 || c === w - 1 || r === h - 1 ? Math.min(m, 1) : m;
      }
    let best = 0;
    for (let r = h - 1; r >= 0; r--)
      for (let c = w - 1; c >= 0; c--) {
        const k = r * w + c;
        if (!d[k]) continue;
        let m = d[k];
        if (c < w - 1) m = Math.min(m, d[k + 1] + 1);
        if (r < h - 1) m = Math.min(m, d[k + w] + 1);
        if (r < h - 1 && c < w - 1) m = Math.min(m, d[k + w + 1] + D);
        if (r < h - 1 && c > 0) m = Math.min(m, d[k + w - 1] + D);
        d[k] = m;
        best = Math.max(best, m);
      }
    out.set(s.key, Math.max(out.get(s.key) ?? 0, 2 * best * res));
  });
  return out;
}
