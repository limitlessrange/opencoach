-- ADR 0051 section 7 (step 1, issue #332): the answer to "Hulp bij plannen". It is no fifth function: three columns next to the switches.
-- planning_on: the stored answer (also while Weekplan is off). planning_chosen_at: when the person last answered, null = never answered.
-- planning_asked_on: the Friday of the one weekend in which the question was on a screen. Everybody starts off and never answered: no backfill.
ALTER TABLE user_functions
    ADD COLUMN planning_on        boolean NOT NULL DEFAULT false,
    ADD COLUMN planning_chosen_at timestamptz,
    ADD COLUMN planning_asked_on  date CHECK (extract(isodow FROM planning_asked_on) = 5),
    ADD CONSTRAINT planning_on_is_chosen CHECK (NOT planning_on OR planning_chosen_at IS NOT NULL);
