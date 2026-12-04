-- Applied by the cart-db container on first start (see docker-compose.yml).

-- 1. Business table.
CREATE TABLE carts (
    cart_id    text PRIMARY KEY,
    owner_type text        NOT NULL,   -- USER | GUEST
    owner_id   text        NOT NULL,   -- userId, or sessionId for a guest
    status     text        NOT NULL,   -- ACTIVE | PURCHASED | CLEARED
    version    bigint      NOT NULL,   -- bumped on every change (JPA @Version)
    updated_at timestamptz NOT NULL
);

-- 2. Outbox table: one row per event, written in the SAME transaction as the carts change.
--    Debezium reads new rows from the WAL and publishes them to Kafka.
CREATE TABLE outbox (
    id             uuid        PRIMARY KEY,
    aggregate_type text        NOT NULL,   -- "cart" -> topic cart-events
    aggregate_id   text        NOT NULL,   -- cartId -> Kafka message key
    event_type     text        NOT NULL,   -- ITEM_ADDED, CHECKED_OUT, ...
    payload        text        NOT NULL,   -- event JSON -> Kafka message value
    created_at     timestamptz NOT NULL
);

CREATE INDEX outbox_created_at ON outbox (created_at);   -- used by the hourly cleanup job

-- Tells Postgres to stream new outbox rows to Debezium. Insert-only: cleanup deletes are not streamed.
CREATE PUBLICATION cart_outbox FOR TABLE outbox WITH (publish = 'insert');
