-- ADR 0021 R28.1: a proposal the model makes in a chat turn has trigger CHAT. V16 is applied, so the check is replaced here.
ALTER TABLE coach_proposal DROP CONSTRAINT coach_proposal_trigger_id_check;
ALTER TABLE coach_proposal ADD CONSTRAINT coach_proposal_trigger_id_check CHECK (trigger_id IN ('T1', 'T2', 'T3', 'T4', 'CHAT'));
