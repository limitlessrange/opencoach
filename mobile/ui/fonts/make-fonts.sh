#!/bin/bash
# Static Archivo instances for Compose on iOS (design v2 system.md §11, must-fix 9: Skia does not reliably apply
# variable axes). Input: the variable Archivo[wdth,wght].ttf from Google Fonts (SIL OFL 1.1, fonts/OFL.txt).
# Usage: ui/fonts/make-fonts.sh <path/to/Archivo[wdth,wght].ttf>   (needs `pip install fonttools`)
# Design v4 §3 weight budget 400 · 440 · 560 · 600 · 640 · 680 · 720 / 760; display widths: verdict/lede 760 at wdth 86,
# answer word 720 at wdth 90; numbers 640 at wdth 84. The v2/v3 weights (500, 650, 700, 750) stay for older screens.
set -euo pipefail
SRC=$1
OUT="$(cd "$(dirname "$0")/.." && pwd)/src/commonMain/composeResources/font"
mkdir -p "$OUT"
for w in 400 440 500 560 600 640 650 680 700 720 750 760; do
  fonttools varLib.instancer "$SRC" wdth=100 wght=$w --static -q -o "$OUT/archivo_text_$w.ttf"
done
for w in 600 640 650 700; do
  fonttools varLib.instancer "$SRC" wdth=84 wght=$w --static -q -o "$OUT/archivo_num_$w.ttf"
done
fonttools varLib.instancer "$SRC" wdth=86 wght=760 --static -q -o "$OUT/archivo_w86_760.ttf"
fonttools varLib.instancer "$SRC" wdth=90 wght=720 --static -q -o "$OUT/archivo_w90_720.ttf"
ls -l "$OUT"
