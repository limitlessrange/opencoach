# Level 5 design choice (user, 2026-11-20)

- **Direction A "Check-up", as is**: body as the hero (big front + back figure) with the morning follow-up question
  beside it; the one-line call comes third. Prototypes: branch `design/level5` (687301e),
  `frontend/app/prototype/{a,b,c}`, `docs/design/level5/directions.md`. Reuse the shared body map (35 L/R ids,
  picker, keyboard, list fallback), follow-up and insight tally from that branch; drop B and C.
- Phone tap targets of the smallest parts are ~24 px: measure them in the build (WCAG 2.5.8 minimum).
- **Added: run map on the last-workout card (and workout detail page).** The GPS track comes from the FIT files we
  already download (`garmin-client/.../fit/`, today only heart rate is read). Shown as a route line only, NO map
  tiles: coloured by HR zone or pace, plain background, A style. Nothing location-related leaves the machine; no
  external map/tile service. Indoor sessions / no GPS → no map, no empty box. Backfill of history is the
  architect's call (the app's own sync may re-fetch FIT files; never from tests or scripts).
- **Body map feedback (user, after seeing A): the body map is fine but could be prettier, and it is very limited;
  more detail.** So the build gets a dedicated body-map design pass (ui-ux-designer, opus) BEFORE the
  frontend implements it:
  - **More detail:** about 60–70 individual muscles/areas with left/right (e.g. upper/middle trapezius, rotator
    cuff, front/side/rear deltoid, biceps, triceps, forearm, pecs, obliques, abs, upper/lower back, glute max/medius,
    hip flexor, adductors, quads split, IT band, hamstrings split, calf (gastrocnemius/soleus), shin, Achilles,
    ankle, foot sole, knee, neck front/back, wrist, hand). The architect fixes the catalogue in ADR 0009.
  - **Usable on a phone:** two levels: tap a region (shoulder, hip, knee, …) → it zooms in and shows its muscles
    large enough to tap (≥ 44 px targets in the zoomed view); desktop/ultrawide may show detail directly.
  - **Prettier:** a refined figure with recognisable muscle shapes and smooth outlines, selected/sore parts clearly
    highlighted by kind and severity; still our own drawing (no copied anatomy art), works in light and dark, not a
    shaded medical poster.
