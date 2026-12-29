# Product wish: energy pacing (owner, 2026-12-06, paraphrased)

## Problem
For people with limited energy (e.g. after an illness or injury) everything costs more energy, and it runs out faster.
The person often notices the tank is empty only when it is too late, and does not see which activities or habits cost
energy or give it back.

## Goal
The app shows how the person's energy runs through the day. Over time the person learns which behaviour helps or harms
their recovery. It combines the direct view of Garmin Body Battery with the habit insights Whoop gives.

## Target user
Someone with limited energy, possibly with less concentration or dexterity. A close relative may look along.

## User stories
1. As a user I see my current energy level and today's course at a glance, so I know whether I can still do something
   or should rest.
2. As a user I get a notification when my energy drops below a threshold I set myself, so I stop in time.
3. As a user I log with one tap what I did (visit, groceries, therapy, nap, screen time), so I can see what it did to my
   energy.
4. As a user I note briefly each day how tired I feel, so the app can put feeling and measurement side by side.
5. As a user I see after a few weeks which activities go with a better or worse next day.
6. As a user I can share a week overview with my therapist or family.

## Functional requirements
MVP
- Garmin link for Body Battery (course through the day), stress, sleep, resting HR and HRV.
- Day view: energy chart with the logged activities on it.
- One-tap activity logging with a fixed set of categories, plus own categories.
- A daily check of perceived fatigue on a 1 to 5 scale.

Later
- Analysis of how behaviour and recovery go together, shown as association, not cause.
- A warning at a low energy threshold.
- A week report to export or share.
- A view-only mode for family.

## Constraints
- Accessibility: large text, high contrast, few screens and no complicated charts. Assume the user tires or gets
  overstimulated quickly.
- Personal baseline: always compare with the person's own normal values, not with general norms.
- Medication: let the user say they take medication (such as beta blockers) and say that HRV scores are then less
  reliable.
- Privacy: this is health data. Store as much as possible locally, ask explicit consent and say clearly that the app is
  not a medical device.

## Technical risk: access to Garmin data
This decides whether the MVP is feasible, so check it first:
- Health Connect and Apple Health drop out for the core function: Garmin does not share Body Battery and HRV status
  with Health Connect, and Apple Health lacks HRV, Body Battery, stress and Training Readiness.
- Garmin Health API: delivers the data (Body Battery, stress, nightly HRV, sleep phases), but only after partner
  approval, and commercial use needs a licence.
- Possible alternative: Garmin's Developer Program now names a variant for individual developers, pull only. Which data
  it gives was not checked; find that out first, because it may be the cheapest route for an app with a handful of
  invite-only users.

## When is it a success?
- The person opens the app every day and logs at least 4 days a week.
- After 4 to 6 weeks the person can name at least one pattern they recognise, e.g. "after a visit I am drained the
  next day".
- Fewer days on which the person went "over their limit", by their own judgment.
