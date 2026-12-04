-- Preserve existing answers and prevent concurrent active practice sessions.
LOCK TABLE sign_practice_sessions, sign_practice_answers IN SHARE ROW EXCLUSIVE MODE;

WITH ranked AS (
    SELECT s.id, s.correct_count, COUNT(a.id) AS answer_count,
           ROW_NUMBER() OVER (
               PARTITION BY s.user_id, s.sign_id
               ORDER BY (COUNT(a.id) > 0 OR s.correct_count <> 0) DESC,
                        COUNT(a.id) DESC, s.started_at DESC, s.id DESC
           ) AS rn
    FROM sign_practice_sessions s
    LEFT JOIN sign_practice_answers a ON a.session_id = s.id
    WHERE s.status = 'IN_PROGRESS'
    GROUP BY s.id, s.user_id, s.sign_id, s.correct_count, s.started_at
)
UPDATE sign_practice_sessions s
SET status = 'ABANDONED'
FROM ranked r
WHERE s.id = r.id AND r.rn > 1
  AND r.answer_count = 0 AND r.correct_count = 0;

-- Fail safely if unresolved duplicates contain saved answers.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM sign_practice_sessions
        WHERE status = 'IN_PROGRESS'
        GROUP BY user_id, sign_id HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate answered practice sessions require manual reconciliation';
    END IF;
END $$;

CREATE UNIQUE INDEX uq_sps_one_active_per_user_sign
ON sign_practice_sessions (user_id, sign_id)
WHERE status = 'IN_PROGRESS';
