-- 5% holdout (no reminders) vs 95% reminded: measures incremental recovery.
INSERT INTO experiment (experiment_id, status) VALUES ('recovery-holdout-v1', 'RUNNING')
ON CONFLICT (experiment_id) DO NOTHING;

INSERT INTO variant (id, experiment_id, name, weight, send_reminders) VALUES
    (1, 'recovery-holdout-v1', 'holdout',   5, false),
    (2, 'recovery-holdout-v1', 'reminded', 95, true)
ON CONFLICT (id) DO NOTHING;
