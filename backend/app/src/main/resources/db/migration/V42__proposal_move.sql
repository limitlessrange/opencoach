-- ADR 0021 R44 (backlog B11 "Verplaats naar..."): the person moves a session through a USER proposal that carries the new date.
-- change_date is the proposed new plan_date of the item (NULL = the day stays); only a USER proposal may carry one, so the coach's
-- propose_change and the triggers T1-T4 can never move a day (R44.1). V18 widened the trigger check last; it is widened here again.
ALTER TABLE coach_proposal ADD COLUMN change_date date NULL;
ALTER TABLE coach_proposal DROP CONSTRAINT coach_proposal_trigger_id_check;
ALTER TABLE coach_proposal ADD CONSTRAINT coach_proposal_trigger_id_check CHECK (trigger_id IN ('T1', 'T2', 'T3', 'T4', 'CHAT', 'USER'));
ALTER TABLE coach_proposal ADD CONSTRAINT coach_proposal_change_date_user CHECK (change_date IS NULL OR trigger_id = 'USER');
