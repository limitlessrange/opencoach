# ADR 0028: The web follows the app's layout (round 1)

Status: accepted (lead, 2026-11-30)
Builds on: ADR 0024 (app redesign; §4.2 Coach tab, §4.3 compact check-in, §4.4 Dagboek in Verloop, §5 web divergence),
ADR 0027 (daily coach note; §7 "the web follows"), `docs/redesign.md` §13.

## Context
The app is primary (user 2026-11-30: focus on the app first); the web was to follow its IA afterwards. Today the web's
navigation is Vandaag · Week · Verloop · Trainingen · Dagboek (`frontend/components/ui/AppShell.tsx`), the coach lives at
`/coach` reached from Week, Eten hangs under Vandaag, and Vandaag has no coach note. The compact check-in (ADR 0024 §4.3)
is already on the web. The settings parity audit (2026-11-30) found one web gap: the admin's Mealie default address
(`PUT /api/admin/mealie`) has no web control.

## Decision (round 1)
1. **Navigation:** Vandaag (`/`) · Coach (`/coach`) · Eten (`/food`) · Week (`/week`) · Verloop (`/verloop`), in this
   order, with the app's words (`nav.today`, `chat.title`, `food.title`, `nav.week`, `nav.days`). The active item covers
   its sub-routes: Vandaag ← `/cijfers`, `/presteren`, `/herstel`, `/slaap`, `/insights`; Coach ← `/coach`;
   Eten ← `/food`; Week ← `/week`; Verloop ← `/verloop`, `/day`, `/workouts`, `/journal`, `/body`, `/exercises`.
   Icons: the existing ones where they fit; Coach and Eten get icons in the same style (designer).
2. **Verloop segments:** a segmented control Overzicht · Trainingen · Dagboek (`verloop.overview`, `nav.workouts`, the
   Dagboek title word) at the top of `/verloop` (Overzicht), `/workouts` (Trainingen) and `/journal` (Dagboek). The URLs
   stay (bookmarks keep working); the control is links (`aria-current`), not client state. Inside Dagboek the existing
   Dagboek | Lichaam scope stays below the segments as the smaller control (as the app, ADR 0024 §4.4). Pages pushed from
   a segment (a workout, a day) are not segments and show no control.
3. **Vandaag coach note (ADR 0027 §7):** the card at the top of Vandaag, above the verdict, only when `GET
   /api/coach/note` is READY: eyebrow `note.title`, the text, a quiet link `note.reply` to `/coach` that focuses the
   composer. WRITING → one re-read after 6 s; failures and NONE → no card, silent; re-read on the page's existing
   re-read triggers (visibility, refresh tokens incl. `note`) but never while the person has scrolled down (the card is
   only inserted at the top). Words `note.title`/`note.reply` from ADR 0027 §8 into the web dictionaries with a parity
   test against that table.
4. **Coach doors:** every web door that went to the coach via Week (the Week eyebrow, "Bespreek het met de coach")
   keeps going to `/coach`; the Vandaag coach line ("Vraag je coach") stays. Nothing else moves.
5. **Settings › Beheer gap:** an admin-only "Standaard Mealie-adres" row in the web settings, editing `PUT
   /api/admin/mealie` with the same words, validation and error lines as the app's page (copy the app's words for it
   into the web dictionaries; parity with the app's dictionary via the ADR or words table they come from).
6. **Not in round 1** (next rounds): header global actions (`+` · Instellingen), the Gewicht page, the settings
   regroup (Account · Coach · Koppelingen · Gegevens · Taal · Beheer · Over), capsule components/edge borders, ⌘1–5 on
   the web.

## Round 2 (lead, 2026-11-30, after round 1 landed; user: "Goooo")
7. **Global actions on every tab root:** Vandaag, Coach, Eten, Week and Verloop show the app's two global actions in the
   page header: `+` (add food: opens the existing web add flow on `/food`, today's date, the current meal slot) and
   Instellingen (`/settings`), the same words and order as the app (`+` · Instellingen, ADR 0024 §4.2 item 3). On wide
   screens the sidebar keeps Instellingen; the header shows `+` only there. One Instellingen per page (round 1's bar on
   the Verloop pages already carries it on the phone: it becomes this header action, not a second one). Accepted (review,
   2026-11-30): on Eten the header `+` (today) and the in-page "Eten toevoegen" (the shown day) both stay, as in the app
   (redesign §8.3: plain glass `+` plus the one ink action in content).
8. **Gewicht page `/gewicht`** (Vandaag's Gewicht readout links to it; Vandaag stays its nav owner), composed from
   existing parts as `docs/redesign.md` §8.2: latest weigh-in, trend line (`weight.down/up/steady/atGoal`), `weight.toGoal`,
   the 90-day weight chart with the goal tick, Streefgewicht and Afvaltempo rows to the coach profile form (pace via the
   existing `?edit=pace` door), the 8-week history and the Je dagdoel row to the food target page. States as §8.2. Words:
   the app's `weight.*` rows (copy into the web dictionaries; parity against the app's PlanDict values is not possible
   from an ADR table, so a web test pins them to the app's NL/EN strings verbatim).
9. **Settings regrouped as the app:** Account · Coach · Koppelingen · Gegevens (sync, Garmin) · Taal · Beheer (admin
   only: users, Mealie default) · Over, in that order, as grouped rows to the existing settings pages; no setting
   disappears; nothing moves to another URL except as rows. `settings.adminGroup` ("Beheer") and any other group word
   come from the app's dictionaries verbatim.
10. **Round 1 design follow-ups:** one chip style under Verloop (match the app's filter chips for both the Trainingen
    type filters and Dagboek | Lichaam); Dagboek's foot "Klaar" button only when arriving from the check-in (keep its
    current query/door), not on the Verloop segment root; the Dagboek | Lichaam group label is a plain word, not "A | B".
11. Still later (round 3): capsule components and edge borders, `.ui-seg` selected state per v4 D23 (surface, never
    ink) incl. Voor | Achter on /body, ⌘1–5.

## Round 3 (lead, 2026-11-30; user: "Go")
12. **Components as the app:** buttons become capsules (fully rounded) in the app's three roles — one ink Primary per
    view, quiet Secondary, plain text — and cards/rows get the app's hairline edge (`outline = edge`) instead of fills
    or shadows where they differ today; the tokens stay the v4 tokens (designer owns `app/ui.css` and the anti-pattern
    tests). Segmented controls follow v4 D23 everywhere: surface2 track, the selected option surface + weight 640,
    never ink — including the check-in's `.ui-seg` and Voor | Achter on /body. Touch targets stay ≥ 44 px.
    *(2026-12-24, #210: Voor | Achter is gone. The map shows front and back beside each other, as the app does, and
    under each other at a much bigger text; `/body?from=today` is the page "Er doet iets pijn" with its way back.)*
13. **No ⌘1–5 on the web (decision):** browsers reserve ⌘1–9 (and Ctrl+1–9) for their own tabs, so a page cannot own
    them reliably; Option/Alt+digits type characters on macOS. The web keeps the nav as its one way between tabs; no
    other tab shortcut is added. (The app keeps its ⌘1–5, ⌘N, ⌘J.)
14. **Round 3 hand-back rulings (lead, 2026-11-30):** the web follows D23 in both themes (chosen option = surface +
    1 px `edge` ring + 640, never ink); the app's GcSegmented keeps its dark-mode ink "Switch" and ink "Answer" styles for
    now — an accepted, recorded difference (D71), to revisit in an app design pass, not a reason to put ink back on the
    web. "Cards get the edge" is read as controls and rows only: web panels stay `surface` without a border (the
    bordered-card anti-pattern). Settings sub-form commits are Secondary (D6/D49). Text fields (app: `surface2` box +
    `edge`; web: `surface` + `edge`) are the next component to align.

## Round 4 (lead, 2026-12-01; user: "Go go go")
15. **Text fields as the app's FormField:** every web text/number/date input and textarea gets the app's field: a
    `surface2` box with a 1 px `edge` outline, `r-control` corners, ≥ 44 px, label above in ink2, the error as words under
    it (not colour alone) and a 2 px outline when invalid; focus keeps the visible focus ring. Drawn in ONE block of
    `app/ui.css` (component sheets only place fields), like D71's buttons.
16. **Week sheds what moved:** the Gewicht foot leaves Week (the app moved weight to Vandaag → Gewicht, WK10; the web
    has `/gewicht` since item 8). The "Coach ›" header link leaves Week (Coach is a nav tab since item 1). The Presteren
    weight card and `/gewicht` keep `WeightRow`. Week at ≥ 1280 never breaks a word mid-word in a day column (wrap at
    spaces; a long single word may shrink or ellipsize, never split).
17. **/gewicht confirms where you save:** saving the pace on `/gewicht` shows the saved state on that page (the same
    words the app uses), not only on `/settings/coach`.
18. **One selection grammar on both platforms:** the designer rules, with dark and light shots of both clients, how a
    chosen *view switch* and a chosen *answer* look, and the app or the web follows that ruling, so D71's "Dark divergence
    (open)" closes. Recorded as a D-entry in `docs/design/v4/decisions.md`.
19. **Tools:** a spot-page fixture (`/api/body/...` for `/body/[part]`) in `tools/fixtures/`, and the design shot run
    reports the per-route count of ink Primary buttons (D6: at most one per view) as a standard line.

**Amendment 2026-12-05 (ADR 0033 §3.3, §3.5):** the web sidebar follows the functions like the app's tab bar (ADR 0024
§4.7): Eten and Week are hidden when off, with the header `+` hidden with Eten; a direct URL to an off function shows
one line with a link to Instellingen › Functies. Instellingen gains the group Functies directly after Account.

**Amendment 2026-12-17 (owner, `docs/design/ux/2026-12-17-check-in.md` question 4; BL-266):** the web's own `/check-in` page is retired;
nothing linked to it. The address redirects to Vandaag (`/`), for bookmarks. With it goes, on the web, the question after which training a
spot got worse (`tagActivityId` on the follow-up): the web sends null, the field stays in the contract (ADR 0009 §7).

## Consequences
- Web and app share one IA for the five main places; muscle memory carries over.
- `/workouts` and `/journal` lose their own nav items but keep their URLs.
- Round 2 and 3 items stay listed in `docs/next-levels.md`.
