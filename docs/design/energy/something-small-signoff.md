# Sign-off #362, on ADR 0035 §7.11 and §12 at 2518803be (designer, 2026-12-28)

**Verdict: signed off.** One proposal the builders need before the brief (P1), three word proposals (P2-P4). Nothing here changes a rule by itself. New picture: `something-small/andere-standen-3380-light.png`.

**Lead's rulings (2026-12-28):** P1, P2 and P3 taken (ADR 0035 §7.11, §12.12). P4 not: the owner approved that line on the pictures. Against the table below: the reminder's `failed` stays on the page beside the block (§12.12).
"The ADR" wins where it says something else; `.ex*` in the design document is `.bs*` in the code.

## 1. Words
- Compared by script (`mock/words.py`): 47 rows, 36 of them exercises. **No row differs** from the appendices except the ‘ ’ quotes, which are right. The two rows about talking are gone, as the owner said.
- **P1, `battery.small.explain`: not in the state `NEVER`.** "Goed, je ziet dit niet meer." stands above "dan staat hier soms iets kleins om te doen": they contradict. Rule: last sentence in `OFFERED`, `OPENED` and `NOT_NOW` only. It makes four sentences where system.md 4.11 allows three: accepted, it is one card on few days.
- **P2, `battery.small.off`.** "bij Instellingen" is true but the switch is two steps in, and the door on the page is called "Instellingen voor Energie". The house form names the page (`energy.consent.stop`, `energy.log.limit`). Proposed: "Goed, je ziet dit niet meer. Weer aanzetten kan in Instellingen › Energie." / "All right, you will not see this again. You can turn it back on in Settings › Energy."
- **P3, `battery.small.switch.sub`.** On that page "laag cijfer" stands under "Melding bij lage energie" and "Jouw grens", which are about the Garmin number. Label stays; proposed sub: "Onder Lichaam, gevoel en hoofd, als een cijfer heel laag is. Nooit vaker dan één keer per week." / "Under Body, feeling and mind, when a score is very low. Never more than once a week."
- **P4, `battery.small.free`, my own miss.** 7 of the 12 texts say "hoeft", and Rustig ademen ends "Dieper ademen hoeft niet." right above "Het hoeft niet, en stoppen mag altijd.". The lead already says "als je wilt". Proposed: "Stoppen mag altijd." / "You can stop at any time." The owner approved the longer line with the pictures, so P2-P4 are his or yours to take.

## 2. The card read from top to bottom
Order on both clients: rows, over-limit, old answer, block, "Aanpassen", "Wat is dit?", reminder. The old answer comes before the block (as `BatteryCard.tsx` draws it now).

| Combination | Verdict |
|---|---|
| **Over-limit skipped** (`complete` does not need it, §2.5) | Web: the last row's hairline and the block's stand 12 px apart. Fix: CSS A below. App: no hairline between rows, so none doubled |
| Over-limit "ja" or "nee", then the block | Good, one hairline |
| Old answer, then the block | Good, one hairline (only a day with both, so practically never today) |
| Closed, open, `NOT_NOW`, with "Aanpassen" under it | Good. The hairline keeps "Aanpassen" from reading as part of the block |
| `NOT_NOW` or `NEVER` with "Niet opgeslagen." | "Goed." and "Niet opgeslagen." stand in one block. Accepted: it comes right after the tap, under the verbs, as an alert |
| `NEVER` with the extra sentence open | Contradicts: P1 |
| Open, with the explanation open | "Het hoeft niet" twice; with P4 once |
| Block and the reminder's `on` line | Good: "Aanpassen" and "Wat is dit?" stand between. The block never touches that hairline |
| Reminder in `failed` while the block comes | The failure goes unsaid. Accepted: it needs a whole check after a failed tap, and the question comes back another day |
| Second "Ongedaan maken" on the page (after "Wat deed je?") | Give the block's verbs `aria-describedby` = its line, on the app the same in the spoken name |

One number for all three parts (§12.3) differs from my text (an order per part). Fine: my last-placed exercise, "Zoals tegen een vriend", is still never anyone's first offer.

## 3. The states I had not drawn
Web, prefix `bs-`; base rules are the `.ex*` rules in `mock/index.html`. All tokens, no new colour, size or motion.
- **A, over-limit skipped:** `.bt-rows + .bs { margin-top: calc(-1 * var(--sp-3)); border-top: 0; }`
- **Closed after opening:** lead and row only. `.bs > .bs-row:last-child { margin-bottom: var(--sp-1); }` App: `s8` between row and lower hairline.
- **Busy:** looks exactly the same: no fade, spinner or word. `aria-disabled`, `cursor: default`; app `semantics { disabled() }` only, as `RemindBlock` does.
- **"Niet opgeslagen." + "Opnieuw":** last in the block, under the verbs, the same line as the reminder's. Add `.bs .bt-fail` to the `.br-ask .bt-fail` rules, plus `margin-bottom: var(--sp-2)` or the 3 px rule nearly touches the hairline. App: the reminder's `RuledText` and `GcButton`, `s8` below.
- **`NOT_NOW` and `NEVER` line:** `en-p` in ink, no lead, no chevron; `tabindex="-1"`, no outline on `:focus`, 2 px ink with 4 px offset on `:focus-visible`. The row has the same ring.
- **Verbs that wrap:** `.bs-verbs .en-textbtn { text-align: left; max-width: 100%; }` (without it "Liever iets anders" is centred at 320 with very large text).
- **Dark:** tokens only. Text on the card, computed: ink 16.3, ink2 9.8 (light 19.3 and 8.6); with "Grote letters" 14.4 or more.
- **iPad and wide web:** nothing of its own. The block is as wide as the card, the chevron ends at the score numbers' edge, text stops at 34rem (app: the card's own text width), verbs side by side. Sizes are the device's own (iPad body 18/26). No second column, no sheet or popover.
- **App row:** lead `ET.small` ink2; title `ET.textStrong`; time `ET.small` ink2; chevron and spoken expanded or collapsed as `BatteryExplain`; at AX sizes the chevron stays at the right and the text wraps.
- **Settings:** the form of the questions switch. App: a section of its own, so its failure line cannot belong to the switch above.

## 4. Pictures the builders make
**Web** (the real page; 390 light unless named)
1. offered. 2. open: 390 light, 390 dark, 1440 light. 3. closed after opening. 4. offered without the over-limit line.
5. not-now with "Niet opgeslagen.": 390 light, and 390 "Grote letters" with `--text 150`. 6. never, explanation open: "Grote letters".
7. open on "Even zonder geluid en scherm" (the longest title): 320, dark, "Grote letters", `--text 150`. 8. `/settings/energie`: 390 light, 390 dark with "Grote letters".

**App** (snapshots)
1. offered: iphone-light, iphone-ax5. 2. open on "Even zonder geluid en scherm": iphone-light, iphone-dark, iphone-ax5, ipad-light. 3. closed after opening: iphone-light.
4. not-now failed: iphone-light, iphone-ax5. 5. never, explanation open: iphone-ax5. 6. open, English: iphone-light. 7. settings: iphone-light, iphone-ax5.

By test, not picture: busy, which part is chosen, the wait of the reminder, focus and scrolling (a snapshot shows neither).
