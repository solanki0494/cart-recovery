-- Runs once when the cart-activity-db container is first created (docker-entrypoint-initdb.d).

-- Latest known state of every cart, built from the cart-events topic.
CREATE TABLE cart_activity (
    cart_id        text        PRIMARY KEY,
    owner_type     text        NOT NULL,   -- USER | GUEST (the scheduler decides who can be reminded)
    owner_id       text        NOT NULL,   -- userId, or sessionId for a guest
    version        bigint      NOT NULL,   -- version of the last applied event; older events are ignored
    last_active_at timestamptz NOT NULL,   -- when the last event happened (event time, not consume time)
    status         text        NOT NULL CHECK (status IN ('ACTIVE', 'PURCHASED', 'CLEARED')),
    timer_pending  boolean     NOT NULL DEFAULT false   -- true = exactly one row in abandonment_timer for this cart
);

-- Detection timers: "check cart X at time T". One row per cart at most.
-- Partitioned by day: old days are dropped as a whole (no bloat from millions of deletes).
-- due_at is never updated (that would move the row to another partition); re-arming inserts a new row.
CREATE TABLE abandonment_timer (
    due_at  timestamptz NOT NULL,
    cart_id text        NOT NULL,
    PRIMARY KEY (due_at, cart_id)          -- also the index the detector uses to find due timers
) PARTITION BY RANGE (due_at);
-- Daily partitions are created / dropped by TimerPartitionJob.

-- Transactional outbox for CartAbandoned events (Debezium publishes new rows to Kafka).
CREATE TABLE outbox (
    id             uuid        PRIMARY KEY,
    aggregate_type text        NOT NULL,   -- topic name: cart-abandoned
    aggregate_id   text        NOT NULL,   -- Kafka key: cartId
    event_type     text        NOT NULL,
    payload        text        NOT NULL,
    created_at     timestamptz NOT NULL
);

CREATE INDEX outbox_created_at ON outbox (created_at);   -- used by the hourly cleanup job

CREATE PUBLICATION activity_outbox FOR TABLE outbox WITH (publish = 'insert');
