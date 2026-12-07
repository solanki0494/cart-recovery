-- Runs once when the reminder-db container is first created (docker-entrypoint-initdb.d).

-- One reminder journey per cart.
CREATE TABLE journey (
    cart_id        text        PRIMARY KEY,
    user_id        text        NOT NULL,
    cart_version   bigint      NOT NULL,   -- version of the idle period the journey is working on
    last_active_at timestamptz NOT NULL,   -- reminder times are counted from here
    status         text        NOT NULL CHECK (status IN ('ACTIVE','PAUSED','CANCELLED','COMPLETED','HOLDOUT','INELIGIBLE')),
    next_stage     int         NOT NULL,   -- 1-based; the reminder waiting to fire
    policy_version int         NOT NULL,   -- fixed for the whole journey
    experiment_id  text,                   -- null = not in an experiment
    variant        text,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL
);

-- Generic scheduler: "run job <key> of <type> at <fire_at>". Knows nothing about carts.
-- Partitioned by day (old days dropped when empty); fire_at is never updated (re-scheduling = new row).
CREATE TABLE scheduled_job (
    fire_at  timestamptz NOT NULL,
    job_key  text        NOT NULL,
    job_type text        NOT NULL,
    payload  text        NOT NULL,
    attempts int         NOT NULL DEFAULT 0,
    PRIMARY KEY (fire_at, job_key)
) PARTITION BY RANGE (fire_at);

-- Jobs that failed max-attempts times. Replay: INSERT them back into scheduled_job.
CREATE TABLE dead_job (
    id        uuid        PRIMARY KEY,
    job_key   text        NOT NULL,
    job_type  text        NOT NULL,
    payload   text        NOT NULL,
    attempts  int         NOT NULL,
    error     text,
    failed_at timestamptz NOT NULL
);

-- Every dispatcher decision: SENT, or SUPPRESSED with a reason. Source of guardrail / operational metrics.
CREATE TABLE notification (
    id         uuid        PRIMARY KEY,
    cart_id    text        NOT NULL,
    user_id    text        NOT NULL,
    stage      int         NOT NULL,
    status     text        NOT NULL CHECK (status IN ('SENT', 'SUPPRESSED')),
    reason     text,                    -- PURCHASED, CLEARED, RESUMED, OPTED_OUT, SKIPPED_LATE, REMINDERS_OFF, CAPPED ...
    variant    text,
    created_at timestamptz NOT NULL
);
CREATE UNIQUE INDEX notification_sent_once ON notification (cart_id, stage) WHERE status = 'SENT';   -- idempotency
CREATE INDEX notification_user_sent ON notification (user_id, created_at) WHERE status = 'SENT';   -- cool-down, cap

-- Transactional outbox for reminder-send events (Debezium publishes new rows).
CREATE TABLE outbox (
    id             uuid        PRIMARY KEY,
    aggregate_type text        NOT NULL,
    aggregate_id   text        NOT NULL,
    event_type     text        NOT NULL,
    payload        text        NOT NULL,
    created_at     timestamptz NOT NULL
);

CREATE INDEX outbox_created_at ON outbox (created_at);   -- used by the hourly cleanup job

CREATE PUBLICATION reminder_outbox FOR TABLE outbox WITH (publish = 'insert');
