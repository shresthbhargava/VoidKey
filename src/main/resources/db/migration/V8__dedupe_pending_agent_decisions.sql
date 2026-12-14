-- At most one PENDING copy of the same suggestion per form.
-- Re-running /analyze used to insert the same PENDING decisions again every time.
-- Remove existing duplicates (keep the oldest) so the unique index can be built.
DELETE FROM agent_decisions a
USING agent_decisions b
WHERE a.status = 'PENDING'
  AND b.status = 'PENDING'
  AND a.form_id = b.form_id
  AND a.action_type = b.action_type
  AND a.targets_json = b.targets_json
  AND a.id > b.id;

-- md5 of the jsonb text, not the jsonb itself: targets hold free-text answers and a
-- btree index entry is capped at roughly 2.7 KB. jsonb::text is a normalised form,
-- so equal jsonb values always hash the same.
-- Partial (WHERE status = 'PENDING'): once a suggestion is accepted or rejected,
-- the row is history and no longer blocks anything.
CREATE UNIQUE INDEX uq_agent_decisions_pending
    ON agent_decisions (form_id, action_type, md5(targets_json::text))
    WHERE status = 'PENDING';
