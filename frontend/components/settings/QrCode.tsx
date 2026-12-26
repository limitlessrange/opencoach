"use client";

import { useMemo } from "react";
import { qrMatrix, qrPath } from "@/lib/qr";

/**
 * The QR code of an otpauth link (ADR 0049 section 3.5): one SVG path, always black on white with a white border of 4 modules, in every theme
 * (a scanner needs the contrast, so no colour here follows the theme). At least 200 px wide, never wider than its column. A text too long
 * for the encoder draws nothing: the key under it is the way in then.
 */
export function QrCode({ text, alt }: { text: string; alt: string }) {
  const matrix = useMemo(() => {
    try {
      return qrMatrix(text);
    } catch {
      return null;
    }
  }, [text]);
  if (matrix === null) return null;
  const size = matrix.length + 8;
  return (
    <svg className="sf-qr" viewBox={`0 0 ${size} ${size}`} role="img" aria-label={alt} shapeRendering="crispEdges">
      <rect width={size} height={size} fill="#fff" />
      <path d={qrPath(matrix)} fill="#000" />
    </svg>
  );
}
