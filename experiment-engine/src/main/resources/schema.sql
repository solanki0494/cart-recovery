CREATE TABLE IF NOT EXISTS experiment (
    experiment_id text PRIMARY KEY,
    status        text NOT NULL              -- RUNNING | STOPPED
);

CREATE TABLE IF NOT EXISTS variant (
    id             int PRIMARY KEY,          -- also the order used when picking a variant
    experiment_id  text    NOT NULL REFERENCES experiment (experiment_id),
    name           text    NOT NULL,
    weight         int     NOT NULL,         -- percent; weights of one experiment add up to 100
    send_reminders boolean NOT NULL          -- false = holdout
);

-- First assignment of a user is stored and reused: no re-bucketing. Also serves as the exposure log.
CREATE TABLE IF NOT EXISTS assignment (
    experiment_id  text        NOT NULL,
    user_id        text        NOT NULL,
    variant        text        NOT NULL,
    send_reminders boolean     NOT NULL,
    assigned_at    timestamptz NOT NULL,
    PRIMARY KEY (experiment_id, user_id)
);
