-- Remove duplicate commit mirror rows before enforcing the intended natural key.
-- The API upsert path expects one row per repository SHA.
DELETE FROM github_commits gc
USING (
    SELECT id
    FROM (
        SELECT
            id,
            row_number() OVER (
                PARTITION BY repo_full_name, sha
                ORDER BY committed_at DESC NULLS LAST, id DESC
            ) AS rn
        FROM github_commits
    ) ranked
    WHERE ranked.rn > 1
) duplicates
WHERE gc.id = duplicates.id;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'uq_github_commit'
          AND conrelid = 'github_commits'::regclass
    ) THEN
        ALTER TABLE github_commits
            ADD CONSTRAINT uq_github_commit UNIQUE (repo_full_name, sha);
    END IF;
END $$;