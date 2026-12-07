-- One abandonment policy, versioned. An update inserts a new version; old versions never change.
CREATE TABLE IF NOT EXISTS policy (
    version           int PRIMARY KEY,
    inactivity_window text        NOT NULL,   -- ISO-8601 duration, e.g. PT30M
    reminder_offsets  text        NOT NULL,   -- comma-separated ISO durations, measured from last activity
    created_at        timestamptz NOT NULL
);

-- Kill switch: false = nobody is reminded, journeys already running included. (ALTER: also upgrades an existing DB.)
ALTER TABLE policy ADD COLUMN IF NOT EXISTS reminders_enabled boolean NOT NULL DEFAULT true;
