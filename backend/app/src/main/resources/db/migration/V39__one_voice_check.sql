-- ADR 0021 R43 (backlog B12): the one-voice measurement. NULL = not judged (the check is off, or the card was never open on its day);
-- AGREE or a disagreement as OneVoice.judge ruled it. Set from NULL, or from AGREE to a disagreement, never otherwise (markOneVoice).
-- Codes only: no text, no level, no date. The owner reads the count with psql (deploy/README.md); no REST or client reads it.
ALTER TABLE coach_proposal ADD COLUMN one_voice text NULL CHECK (one_voice IN ('AGREE', 'ABOVE_CALL', 'EASIER_THAN_CALL'));
