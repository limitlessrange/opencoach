# Retro 016: Level 12, "make it a BEAUTIFUL app" (2026-11-23)

## What happened
- User: "let your best (team of) UX agents look at the app … make it a BEAUTIFUL app … discuss which button goes
  where, which buttons sit together, which colours where." Main ran four designer proposals (visual, interaction,
  dataviz, platform) → debates → decisions D1–D26 + system.md + mocks (`docs/design/v4/`) → web builder and app builder
  in parallel. The app builder first ran the SwiftUI shell spike (ADR 0012 amendment): GO, all five checks.
- Verification on merged main: web 1,099 tests + lint/typecheck/build (at merge 1621089, plus 13bc640); app
  `:shared:jvmTest` 160, `:shared:iosSimulatorArm64Test` 160, `:mobile-ui:jvmTest` 6, 0 failures (`--rerun-tasks`).
  Backend unchanged this level. Production web rebuilt and 200 on LAN; app installed on the user's iPad via Xcode MCP.

## Keep
- Debates between named design roles produced concrete placement rules (one ink button per screen, destructive last
  and set apart, spots as their own rows) that both builders could follow without new questions.
- Spike-first with explicit go/no-go checks and a written fallback: the risky shell choice was settled in evidence,
  not opinion, and the work kept regardless of the outcome (AppHost, AccentColor) landed first.
- Measuring the real fold from a simulator screenshot (789.7 pt) instead of trusting a constant.

## Change
- The user asked for agents to click through the app with the Xcode MCP. DeviceInteractionSynthesize returned
  "Session not found" across agents, and later the classifier denied it; XCUITests covered the gestures instead.
  Next time: main verifies one Synthesize call itself before briefing an agent on it, and offers XCUITest as the plan.
- Disk ran out mid-level (macOS swap + Docker cache). Keep the `df -h /` gate before every heavy build and prune our
  own build outputs (DerivedData, `mobile/ui/build`) as soon as a builder finishes.
- No agentic-specialist pass this level (short close-out before the move to T3 Code); harness unchanged.
