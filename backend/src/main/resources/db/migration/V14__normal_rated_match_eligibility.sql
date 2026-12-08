-- Normal results previously left the eligibility flag false until settlement.
-- Special results and ledger history are not modified.
UPDATE matches m SET rating_eligible = true
FROM competitions c
WHERE m.competition_id = c.id AND c.competition_type = 'RATED'
  AND c.status IN ('RUNNING','RESULT_CONFIRMING')
  AND m.status = 'COMPLETED' AND m.result_type = 'NORMAL' AND NOT m.rating_eligible;
