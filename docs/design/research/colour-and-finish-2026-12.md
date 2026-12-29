# Research: colour and "finished" look (2026-12-07)

- Trigger: owner, 2026-12-07: not happy with the look and feel; it looks fine but far from finished, and colour is
  missing. Asked for (1) online research into well-designed apps, (2) skills that steer the agents better.
- Status: research only. No design system or code changed. The decisions in §5 are the owner's.
- Earlier research: `../inspiration.md` (2026-11-22). That study already listed these apps. Its conclusion was "keep
  one accent, colour only for verdicts", and v4 went further than that.

## 1. Diagnosis: the grey is our own rule

The current look is grey because v4 "Steen en inkt" (`../v4/system.md` §2) chose it, not because the build failed:

| v4 rule | Effect on screen (`../v4/app-shots/today-393-light.png`) |
|---|---|
| §2.1 neutrals at chroma ≤ 0.012 ("warm grey") | the canvas, panels and text are all stone and ink |
| §2.4 "accent: **there is no accent token**" | buttons, links, selection and the tab bar are all black |
| §2.4 metric hues: "never buttons, links, focus, selection, backgrounds, state" | colour appears only as 8 px dots and thin chart lines |
| §2.4 `bg`/`surface`: "never gradients, glass, state tints" | no surface can carry mood or meaning |
| §6 "colour = identity, never verdict; no accent in a plot" | readiness, the most important number, has no colour |
| anti-patterns: "slate + orange", "green/red on every metric", "tinted alert boxes" | the agents read these bans as "avoid colour" |

Every rule makes sense on its own (accessibility, no generic SaaS look, no false verdicts). Together they remove every
place where colour could go. The designer agent followed them faithfully, so "not finished" is partly "too correct, no
character". The fix starts in the design system and the agent instructions. Restyling individual components will not
fix it.

## 2. What well-made apps do with colour (2025–2026)

| App | What they do with colour | What we can take |
|---|---|---|
| **Oura** (redesign Oct 2025, design by Instrument) | Dropped the card layout for a more open one. The **palette shifts with the member's biometrics** (the day's state colours the app). The Vitals screen has **colour-coded sections** that show where attention is needed. iOS 26 adds Liquid Glass to the tabs. | A "day colour": the readiness state tints the Today hero, not a pill or a badge. Colour-coded domains. |
| **WHOOP** | A narrow, loud palette on a dark background. Recovery is green `#16EC06` (67–100), yellow `#FFDE00` (34–66) and red `#FF0026` (0–33), "for specific sets of data and performance indicators". The 2025 Home has new dials for Sleep, Recovery and Strain. | Colour *is* the verdict for the one score that is a verdict. Everything else stays quiet. |
| **Gentler Streak** (Apple Design Award 2024, Social Impact) | Data in a "colorful, approachable design". The aim is a "soft, cozy, warm, homey atmosphere". The readiness bar is a green stripe with an orange heart. There is a mascot (Yorhart), illustrations, transitions, "cute surprises". | Warmth comes from illustration, motion and tone, not only from hue. A friendly, not clinical, readiness meter. |
| **Bevel** | Three big percentage scores (Strain, Recovery, Sleep). The Strain chart is colour-coded by low, normal and high ranges. Orange accents in cards. Dense but colourful. | Range bands *in* colour (we draw "je normaal" in grey). |
| **Runna** | A dark base with a saturated "pace" blue and a warm coral, and a friendly geometric sans. Reviewers call it "soft but energetic". | One brand pair (cool and warm) gives a recognisable identity. |
| **Apple Fitness / Health** | One hue per domain (red Move, green Exercise, blue Stand; per-category colours in Health), used on icons, headers and charts alike. | Our five metric hues already exist. Let them colour headers, icons and tiles, not only the lines. |

Patterns across these apps:

1. **One state colour for the day.** The readiness verdict is shown in colour (WHOOP, Oura, Gentler Streak). That is
   exactly the one place where our anti-pattern allows a verdict, and we still left it grey.
2. **Domain colour beyond the chart.** Each area (sleep, recovery, training, food, weight) has its hue on its header,
   icon, tile tint and chart. You know where you are before you read.
3. **Tinted surfaces, not grey boxes.** Low-chroma tints of the domain or state hue (Oura's colour-coded cards) give
   depth without being loud.
4. **A brand accent** for the primary action and the selected tab. An all-black primary reads as "unfinished
   wireframe".
5. **Finish comes from more than colour:** illustration or a mascot, small motion (Gentler Streak), polished empty
   states, and app icon and splash work.

## 3. Proposed direction for v5 (for the owner and ui-ux-designer, not binding)

Keep what works: Archivo type, the hierarchy (the headline answer first), the contrast checks (`final/tokens.py`), and
colour plus shape for colour-blind users. Change the colour roles:

| Change | Concretely |
|---|---|
| **Brand accent** (new token `accent`, light and dark) | Primary button, selected tab, links, focus. One warm hue, for example a saturated coral/terracotta or a "pace" blue. Mock both. |
| **Day colour** (readiness state: rustig / normaal / fit) | A tinted Today hero background (low chroma) and a coloured state icon. Three states, never red-as-alarm. Colour plus word plus shape. |
| **Domain colour everywhere in its domain** | The metric hues may tint the domain tile, the header icon, the "je normaal" band and the page header of Herstel, Slaap, Eten, Gewicht and Trainingen. Each hue gets a tint pair (fill and ink) per mode. |
| **Remove the blanket bans** | Change "never backgrounds/state" (§2.4) and "no tinted boxes" (anti-patterns) to precise rules: *which* surfaces may tint, max chroma, contrast floors. |
| **Polish layer** | One illustration style for empty and first-run states, an app icon pass, and motion (one choreographed entrance per day already exists; add press and transition states). |

Write the new rules as positive instructions ("tint the domain tile with `<domain>-tint`"), not only as bans. Agents
follow bans literally, and a ban list with no "do" produces grey (§1).

## 4. Skills that can steer the agents

Sources are vendor and agency blogs with one-shot tests (see the list at the end), so treat them as directional.

| Skill | What it does | Colour? | Fit for us |
|---|---|---|---|
| **Impeccable** (`pbakaus/impeccable`; `/plugin marketplace add pbakaus/impeccable`) | 20+ commands: `critique`, `audit`, `polish`, `bolder`, `quieter`, **`colorize`**, `typeset`, `harden`, `adapt`, plus `npx impeccable detect src/` (62 deterministic anti-"AI slop" rules, CI-able). `init`/`document` write PRODUCT.md and DESIGN.md. | **Yes**, the only one with a colour lever, and the only one that visibly changed the palette in tests. | **Best fit.** Made for improving *existing* UI. Use `critique` → `colorize` → `polish` on the web. Do not run `init`/`document` (they would compete with `docs/design/v4`). Costly (~25 min a run). |
| **Anthropic frontend-design** (already installed: `frontend-design:frontend-design`) | A short file: pick a direction, a named palette and named type before coding; bans template defaults. | Partial: asks for a cohesive palette, gives none. | Already there. Useful for the v5 mock-up round. |
| **UI UX Pro Max** (`nextlevelbuilder/ui-ux-pro-max-skill`) | A database of ~194 palettes, 74 font pairs, 141 UX rules; lookup, no critique. | A direct palette lookup, but it converges on the category's typical look. | Optional as a palette idea source only. |
| **Taste Skill** (`Leonxlnx/taste-skill`) | Dials for layout, motion and density; landing-page oriented; checks its own render in a browser. | No (layout, motion, density). | Low; aimed at marketing sites. |
| **Emil Kowalski skills** (`emilkowalski/skills`) | Motion only: `animate`, `review-animations`, `find-animation-opportunities`. | No. | Later, for the "polish" layer (web). |
| **iOS / HIG** (`ehmo/platform-design-skills` → `ios-design-guidelines`; `raintree-technology/apple-hig-skills`; `wshobson/agents` → `mobile-ios-design`) | HIG reference and review for SwiftUI/UIKit, incl. Dark Mode and accessibility. | Indirect (system colours, tint). | Useful for the SwiftUI shell and native feel; none covers Compose Multiplatform. |
| `web-design-guidelines` (already installed) | Reviews UI code against the Web Interface Guidelines. | No. | Keep as the pre-ship check. |

Advice from every source: **one design-direction skill at a time.** Two skills give the agent two rule sets that clash,
and no public skill knows our tokens. So the strongest lever stays our own: a project skill (`.claude/skills/
garmincoach-design/SKILL.md`) that points the `ui-ux-designer` and the implementers to the v5 tokens, the colour roles
and the "do" rules, with Impeccable used as a critique and colourise tool on top.

## 5. Open decisions for the owner

1. Do we start a **v5 colour round** (amend §2 of the system and the anti-patterns), with the `ui-ux-designer` mocking
   2–3 colour directions on the stub stack for you to choose from?
2. Which mood: warm and friendly (Gentler Streak), bold and sporty on dark (WHOOP/Runna), or calm with a day colour
   (Oura)?
3. Install **Impeccable** (project-scoped, web first) and an **iOS HIG skill** for the app? These are third-party code
   that runs in the agents' sessions.

## Sources

- Gentler Streak: https://developer.apple.com/news/?id=3m0ht22s · https://sketch.com/blog/gentler-streak
- Apple Design Awards 2025: https://developer.apple.com/design/awards/2025/
- Oura redesign: https://9to5google.com/2025/10/20/oura-app-redesign/ ·
  https://www.techcrunch.com/2025/10/20/oura-launches-redesigned-app-and-cumulative-stress-feature ·
  https://www.droid-life.com/2025/11/13/oura-ring-app-gets-big-facelift-ai-gets-more-access-to-your-metrics/ ·
  https://instrument.com/work/oura-app
- WHOOP: https://developer.whoop.com/assets/files/WHOOP%20-%20Brand%20&%20Design%20Guidelines-bdea3554e94b4ea09e68695b1e8dc8e7.pdf ·
  https://www.925studios.co/blog/whoop-design-breakdown ·
  https://www.whoop.com/us/en/thelocker/everything-whoop-launched-in-2025/
- Bevel: https://www.bevel.health/ · comparison: https://healthgenieapp.com/blog/athlytic-vs-bevel-vs-gentler-streak.html
- Runna: https://screensdesign.com/showcase/runna-running-training-plans ·
  https://thealexcode.blogspot.com/2025/04/runna-app-critique.html
- Skills: https://github.com/pbakaus/impeccable · https://github.com/Leonxlnx/taste-skill ·
  https://github.com/nextlevelbuilder/ui-ux-pro-max-skill · https://github.com/anthropics/skills/tree/main/skills/frontend-design ·
  https://github.com/emilkowalski/skills · https://veloxthemes.com/blog/impeccable-vs-taste-skill ·
  https://www.paralect.com/skills/top-design-skills · https://modeinspect.com/blog/claude-design-skills ·
  https://github.com/JaimeJunr/claude-code-frontend-skills ·
  https://github.com/wilwaldon/Claude-Code-Frontend-Design-Toolkit
- iOS skills: https://claudeskills.info/skills/ehmo/platform-design-skills/ios-design-guidelines/ ·
  https://awesome.ecosyste.ms/projects/github.com%2Fraintree-technology%2Fapple-hig-skills ·
  https://claudemarketplaces.com/skills/wshobson/agents/mobile-ios-design
