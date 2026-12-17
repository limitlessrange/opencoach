# Laws of UX, applied to OpenCoach

The list is Jon Yablonski's, https://lawsofux.com/ (each law: `https://lawsofux.com/<slug>/`). The wording, the use and the
warnings are ours. A law explains why something is hard; it does not prove that it is. Cite at most two per finding.

## Attention: what is seen first

| Law | What it says | Decides here | Misuse |
|---|---|---|---|
| Von Restorff (`von-restorff-effect`) | The one thing that differs is noticed and remembered | One Primary and one day colour per screen | Three accents: nothing differs any more. Colour as the only difference |
| Selective attention (`selective-attention`) | People filter out what does not serve their goal, and miss changes elsewhere | A change (new advice, stale data) shows where they look | A banner at the top: it is read as an advert |
| Serial position (`serial-position-effect`) | First and last are remembered best | The verdict first, the action last; least used in the middle | Reordering a list that has a natural order (days, meals) |
| Prägnanz (`law-of-pr%C3%A4gnanz`) | People read the simplest shape they can | A glyph or chart has one reading at glance size | Decorating the body map or the batteries until the shape is lost |

## Grouping: what belongs together

| Law | What it says | Decides here | Misuse |
|---|---|---|---|
| Proximity (`law-of-proximity`) | Near means related | Space first: a label sits closer to its own field than to the next | Equal gaps everywhere |
| Common region (`law-of-common-region`) | A shared area means a group | One card per question | A card around everything (an anti-pattern here) |
| Similarity (`law-of-similarity`) | Looks alike, is alike | What can be tapped looks tappable and nothing else does | A data word in the colour of a link |
| Uniform connectedness (`law-of-uniform-connectedness`) | Connected elements relate most strongly | A session and the morning after it, a choice and its result | Lines in charts that suggest a link the data does not show |
| Chunking (`chunking`) | Groups are easier than a row of loose items | Day by meal, week by day, numbers with their unit | Groups by our data model instead of by question |

## Thinking: how much it costs

| Law | What it says | Decides here | Misuse |
|---|---|---|---|
| Cognitive load (`cognitive-load`) | Mental room is limited; noise uses it up | Remove what does not serve the task before explaining it | Removing the reason behind a verdict as well |
| Working memory (`working-memory`) | A few items for a few seconds | Carry the number along to the next screen | Comparing two days on two screens |
| Miller (`millers-law`) | Memory span is small and differs per person | Group long content | "Never more than seven items": a visible list is not memorised. The source itself warns against this |
| Hick (`hicks-law`) | More and harder choices take longer | One recommended way to log food, the others visible but quieter | Hiding choices so deep that finding them costs more |
| Choice overload (`choice-overload`) | Too many options paralyse | Product matches: a short list, best first, plus a way out | Hiding that there were more |
| Occam (`occams-razor`) | Prefer the simplest that still works | Two designs with the same result: the one with fewer parts | Using it to drop a state (error, empty) |
| Tesler (`teslers-law`) | Some complexity cannot go away; someone carries it | The app carries it: units, portions, time zones, which source won | Simplifying by asking the person |
| Mental model (`mental-model`) | People act on how they think it works | Name things after their idea ("je normaal"), not after our calculation | Explaining our model instead of fitting theirs |
| Jakob (`jakobs-law`) | People expect what other apps do | Platform controls and known patterns for food logging, chat, calendar | Copying an app's flaws, or an unfamiliar trick for a routine action |
| Active user (`paradox-of-the-active-user`) | People start; they do not read | Explanation at the moment of use, short | A tour at the first start |
| Cognitive bias (`cognitive-bias`) | Shortcuts colour judgement, ours too | Show sample size and the counter-example. Evaluators: look for what contradicts you | Steering someone towards the answer we like |

## Acting: speed and effort

| Law | What it says | Decides here | Misuse |
|---|---|---|---|
| Fitts (`fittss-law`) | Near and large is hit faster | ≥ 44 pt (Energie 56), main action within thumb reach, space between opposites | Making everything large |
| Doherty (`doherty-threshold`) | Under about 400 ms feels like working together | Answer a tap at once, then load | A fake delay to look thorough: not in OpenCoach |
| Postel (`postels-law`) | Accept broadly, answer precisely | "7,5", "7.5 km", half a sandwich: understood, and shown back as understood | Accepting silently and guessing wrong |
| Parkinson (`parkinsons-law`) | A task fills the time it is given | A check-in is short and looks short | A countdown |
| Pareto (`pareto-principle`) | A few things carry most of the value | Improve T1 to T3 before the rarest screen | Forgetting the few who need the rare path (large text, no Garmin) |
| Flow (`flow`) | Right difficulty and direct feedback keep people going | During a workout: no interruption, next set ready | Keeping people in the app; a coach should be finished quickly |

## Feeling: what stays

| Law | What it says | Decides here | Misuse |
|---|---|---|---|
| Aesthetic-usability (`aesthetic-usability-effect`) | Beautiful feels easier, and hides small problems | Why finish matters. Why an evaluator does the task before judging the look | "It looks good, so it works" |
| Peak-end (`peak-end-rule`) | The strongest moment and the end colour the memory | What you see after logging, after a workout, after an error | Confetti |
| Goal gradient (`goal-gradient-effect`) | Closer to the goal, more effort | Progress in onboarding and in a running sync | Pushing on food or weight: someone near a limit must not be urged on (O3) |
| Zeigarnik (`zeigarnik-effect`) | Unfinished things stick | An open draft or unanswered spot is easy to find again | Made-up progress, red dots or guilt. Progress shown here is always real |
