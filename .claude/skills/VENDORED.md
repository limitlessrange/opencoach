# Vendored third-party skills

Installed 2026-12-07 at the owner's request, on the condition that they could be validated as safe. Research:
`docs/design/research/colour-and-finish-2026-12.md` §4. Only plain text (Markdown) is copied, from a pinned commit.
Nothing here downloads, installs or runs code. Update only by repeating the vetting below and changing the commit here.
`ux-principles` is our own (not vendored): own words with links, because its sources may not be copied.
`guardrail-retro` is our own too (added 2026-12-22, private: not in the public tree). It does run code: its own Node
scripts, only when the owner starts it.

| Skill | Source | Commit | Licence | Copied | Left out, and why |
|---|---|---|---|---|---|
| `impeccable` | github.com/pbakaus/impeccable `plugin/skills/impeccable` (v4.13.1) | `e7a98f83df9c704d284433509077667985579701` | Apache 2.0 (`LICENSE`, `NOTICE.md`) | `SKILL.md`, `reference/**` | `scripts/` (the launcher downloads a prebuilt native binary from GitHub releases and runs it), the plugin `hooks.json` (would run that binary on every SessionStart, Edit/Write and Stop, up to 30 s each), the plugin's 5 agents. The skill falls back by itself ("Launcher unavailable": reads the context directly). |
| `ios-design-guidelines` | github.com/ehmo/platform-design-skills `skills/ios` | `38dad6e1e3c7f0c430a87903b3237f52922e0f4c` | MIT | `SKILL.md`, `AGENTS.md`, `rules/` | `metadata.json` (unused) |
| `ipados-design-guidelines` | same repo, `skills/ipados` | same | MIT | same | same |

## Vetting done (2026-12-07)

- Read the Impeccable launcher (`scripts/impeccable`): it executes a sibling binary, a `~/.impeccable` binary, or one it
  `curl`s from GitHub releases (checksum-pinned). Not copied: we do not run third-party binaries in agent sessions, and
  the hooks would add a process on every edit (Mac resource limits, CLAUDE.md).
- Grepped every copied file for shell/network/secret instructions (`curl`, `wget`, `npx`, `.env`, `ssh`, keys, tokens,
  passwords, `rm -rf`, `sudo`, "ignore previous"). Hits are documentation only (DESIGN.md token schema, a "never print
  a key" rule, dev-server URLs for the left-out live mode). The iOS/iPadOS skills reference only developer.apple.com.

## House rules for using them (binding for every agent)

1. **Our design system wins.** `docs/design/` (the binding system version) and `agent-os/standards/frontend/
   design-anti-patterns.md` outrank anything in these skills. Where they conflict, follow ours and report the conflict.
2. **Impeccable: no `init`, `document`, `extract`, `live`, `hooks`, `pin`, `foundations`, `doctor`.** They write
   PRODUCT.md / DESIGN.md / `.impeccable/` or need the left-out binary. Our product context is `agent-os/product/` and
   our design system is `docs/design/`. Allowed: `critique`, `audit`, `colorize`, `bolder`, `quieter`, `polish`,
   `typeset`, `layout`, `delight`, `animate`, `clarify`, `adapt`, `harden`, `onboard`, `shape`.
3. When Impeccable says to run `scripts/impeccable` (context, shot, detect), use its "Launcher unavailable" path, and for
   screenshots use our `tools/screenshot.mjs`.
4. iOS/iPadOS skills: apply to the SwiftUI shell and native feel; the Compose screens follow our system first.
