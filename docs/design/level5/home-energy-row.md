# Level 5 home: the energy row (spec, not wired)

> **Superseded (2026-11-21, Level 6) by [`docs/design/system.md`](../system.md).** Kept as history; where it disagrees with the system, the system wins.

- Status: **design spec** for the frontend-lead. Date 2026-11-20. Owner: `ui-ux-designer`. No data wiring, no
  contract change: it uses the existing `PUT /api/checkin/today` (`{ energy }`, ADR 0009 section 7) and
  `GET /api/home` `checkin`.
- Problem: the home has no energy input, yet today's check-in energy feeds the call (`ENERGY_LOW`). Energy now only
  lives on Day details, a page you open after the call has been made. The input that changes the call must sit on the
  page that shows the call, before it.

## Where

The energy row is the second **morning question**, directly under the follow-up and above "So today", inside
`.hm-ask` (the same wrapper, so it moves with the follow-up at every width):

| Width | Place |
|---|---|
| < 64rem (360) | date, follow-up, **energy**, body figure, call, ... Both questions sit in the first screen; the figure follows. |
| 64-120rem (1440) | right column, row 1: follow-up, **energy**; then "So today" in row 2. The answer changes the call right under it. |
| >= 120rem (3440) | middle column, row 1 (same as the follow-up). |

Why here and not in the call: the call is the consequence; the questions are the input. Putting the row inside the
call section would mix "what you told me" with "what I conclude". Why not under the body figure: at 360 that is a
screen and a half down, after the moment the call has been read.

With no follow-up due the energy row is the only question; `.hm-ask:empty` then no longer applies, which is correct.

## Markup

One radio group, five equal steps, numerals (no faces, stars or emoji: Level 4 anti-pattern). The end labels are words
under the ends, not inside the buttons. It saves on change (one tap, no Save button: a 1-5 pick is one decision, and
the follow-up's Save already shows the deliberate two-step pattern for the richer question). Re-tapping another number
replaces the value.

```tsx
<fieldset className="hm-energy" aria-describedby="hm-energy-ends">
  <legend className="hm-energy-q">How is your energy this morning?</legend>
  <div className="hm-energy-steps">
    {[1, 2, 3, 4, 5].map((n) => (
      <label key={n} className="ciRadio">
        <input type="radio" name="energy" value={n} checked={energy === n} onChange={...} />
        <span>{n}</span>
      </label>
    ))}
  </div>
  <p id="hm-energy-ends" className="hm-energy-ends">
    <span>1 empty</span>
    <span>5 full of energy</span>
  </p>
  <p className="hm-energy-status" role="status">{/* "Saved. Today's call is updated." | error text */}</p>
</fieldset>
```

- Reuse `.ciRadio` (checkin.css) for the steps so Home and Day details share one control and one selected style
  (`--c-selected` / `--c-on-selected`). Do not invent a second segmented style.
- Saved state: the checked step is filled; the status line says "Saved. Today's call is updated." after the
  `/api/home` re-read lands (the same quiet re-read the body log uses). On failure: "Could not save your energy. Try
  again." in `--c-ink`, focus stays on the group.
- Already answered (`home.checkin != null`): the row shows the chosen step checked; no "Edit" mode, a tap changes it.

## CSS (goes in `components/home/home.css`)

```css
/* The second morning question: five equal steps on one line, end words under the ends. */
.hm-energy {
  border: 0;
  margin: var(--sp-5) 0 0;
  padding: 0;
  min-width: 0;
}
.hm-energy-q {
  font-family: var(--font-display);
  font-size: var(--fs-lead);
  font-weight: var(--fw-display);
  line-height: 1.3;
  margin: 0 0 var(--sp-3);
  padding: 0;
}
.hm-energy-steps {
  display: grid;
  grid-template-columns: repeat(5, minmax(44px, 1fr)); /* 5 x 62 px at 360: the same thumb size as the follow-up */
  gap: 0;
}
.hm-energy-steps .ciRadio input + span {
  width: auto; /* fill the column instead of .ciRadio's fixed 56 px */
  min-height: 52px; /* matches .fuc-answers so the two questions read as one block */
  margin-left: -1px; /* shared borders, like the follow-up's segmented row */
  border-radius: 0;
}
.hm-energy-steps .ciRadio:first-child input + span {
  margin-left: 0;
}
.hm-energy-ends {
  display: flex;
  justify-content: space-between;
  margin: var(--sp-1) 0 0;
  font-size: var(--fs-meta);
  color: var(--c-ink-3);
}
.hm-energy-status {
  margin: var(--sp-2) 0 0;
  font-size: var(--fs-small);
  color: var(--c-ink-2);
  min-height: 1.5em; /* reserve the line: no jump when "Saved" appears */
}
@media (min-width: 64rem) {
  .hm-energy-steps {
    max-width: 24rem; /* five numbers do not need the full column; the follow-up's four words do */
  }
}
```

Contrast: the steps reuse tokens already checked at Level 4 (`--c-ink` on `--c-surface`, `--c-on-selected` on
`--c-selected`, both themes >= 4.5:1); end words are `--c-ink-3` on `--c-bg` (light 5.75:1, dark 6.9:1, computed).

## Anti-patterns avoided

No faces/stars/emoji (Level 4 entry), no pill badges, no tinted "saved" box (status is a plain line), no centred
generic empty state. The scale is ordinal and equal-step, and it says so with numerals and two end words.
