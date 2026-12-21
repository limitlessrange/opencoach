/*
 * The one face of design v2 "Instrument" (docs/design/v2/system.md §5): Archivo, SIL OFL 1.1, self-hosted by next/font
 * at build time (the build downloads the files from Google Fonts; the browser never contacts Google).
 *
 * The variable font with its width axis: text sets width 100, numerals width 84 (`font-stretch: 84%` on `.num`), so
 * one file covers both roles. display: swap shows the metric-matched fallback until the face arrives.
 */
import { Archivo } from "next/font/google";

export const archivo = Archivo({
  subsets: ["latin"],
  axes: ["wdth"],
  variable: "--font-archivo",
  preload: true,
  display: "swap",
});

/** The variable class, for <html>. */
export const fontVariables = archivo.variable;
