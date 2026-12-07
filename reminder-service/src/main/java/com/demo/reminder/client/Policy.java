package com.demo.reminder.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record Policy(int version, List<Duration> reminderOffsets, boolean remindersEnabled) {

    /** Used only if policy-configuration has never answered (version 0 = built-in default). */
    public static final Policy DEFAULT = new Policy(0,
            List.of(Duration.ofMinutes(30), Duration.ofHours(1), Duration.ofHours(24)), true);

    public int stages() {
        return reminderOffsets.size();
    }

    /** When reminder <stage> (1-based) is due: counted from the last activity, not from detection. */
    public Instant fireTime(Instant lastActiveAt, int stage) {
        return lastActiveAt.plus(reminderOffsets.get(stage - 1));
    }
}
