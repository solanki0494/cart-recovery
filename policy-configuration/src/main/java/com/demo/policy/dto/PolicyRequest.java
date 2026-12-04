package com.demo.policy.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Duration;
import java.util.List;

/** Body of PUT /policy, e.g. {"inactivityWindow": "PT30M", "reminderOffsets": ["PT30M", "PT1H", "PT24H"]} */
public record PolicyRequest(
        @NotNull Duration inactivityWindow,
        @NotEmpty List<@NotNull Duration> reminderOffsets) {
}
