package com.demo.policy.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Duration;
import java.util.List;

/**
 * Body of PUT /policy, e.g. {"inactivityWindow": "PT30M", "reminderOffsets": ["PT30M", "PT1H", "PT24H"], "remindersEnabled": true}
 * remindersEnabled is the kill switch; leave it out to keep its current value.
 */
public record PolicyRequest(
        @NotNull Duration inactivityWindow,
        @NotEmpty List<@NotNull Duration> reminderOffsets,
        Boolean remindersEnabled) {
}
