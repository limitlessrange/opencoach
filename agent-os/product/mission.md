# Product Mission

## Problem

Garmin collects a lot of health and training data but does little to explain what it means for the person wearing the watch. Its "how you feel today" metrics (Body Battery, Training Readiness, HRV status) are based only on sensor data and can't be checked against how you actually feel. Garmin also doesn't answer the questions that matter most for training decisions:

- How did my body respond to this session (e.g. yoga, or a high-intensity basketball practice)?
- Am I getting fitter over time, or do I need to be careful?
- How should I adjust my training when I'm stiff, sore or in pain?

OpenCoach (formerly GarminCoach; ADR 0039) started as the dashboard Garmin should have built and grew into a personal
coach: one you run yourself, open source, with your own key and your own data. It works with Garmin and without one.

## Target Users

First, the creator: an active person who combines sports such as basketball (high heart-rate, intermittent effort) with recovery work such as yoga, and wants to perform better without overdoing it.

Later, other Garmin users with the same needs. The app is built for one user first, but designed so more users can be added without a rewrite.

## Unique Selling Point

> **OpenCoach learns what works for *your* body.** It links how you trained and how you *say* you feel to how you
> actually recovered, and tells you in one sentence.

1. **Personal cause and effect.** For each session type and habit, it measures the effect on *your* next morning,
   sized against *your* normal day-to-day variation. Garmin shows the morning but never says what the yoga did.
2. **Your verdict next to the sensor's.** A 10-second morning check-in sits next to Garmin's numbers, and the gap
   between the two is itself an insight.
3. **Your history, used honestly.** It shows sample sizes, says "not enough data yet" instead of guessing, and
   presents associations, not medical advice.

A screen that only shows Garmin's metrics more beautifully is not enough; each screen should lead with a "so what".
Background and research: `docs/product/usp-and-next.md` (2026-11-20).

## Solution

A personal training dashboard built on Garmin's official API that:

- **Shows how the body responds to each session.** It links a workout to what happens afterwards: heart-rate recovery, HRV and sleep that night, and readiness the next day.
- **Shows long-term trends in plain terms.** It answers "am I getting fitter, or should I be careful?"
- **Combines sensor data with how you actually feel** (later phases). Daily check-ins and pain or stiffness reports are compared with Garmin's metrics and used to adjust workouts.

Start small and add features step by step.
