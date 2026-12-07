package com.demo.policy.dto;

import com.demo.policy.entity.Policy;

import java.time.Duration;
import java.util.List;

public record PolicyResponse(
        int version,
        Duration inactivityWindow,
        List<Duration> reminderOffsets,
        boolean remindersEnabled) {

    public static PolicyResponse of(Policy policy) {
        return new PolicyResponse(policy.getVersion(), policy.getInactivityWindow(), policy.getReminderOffsets(),
                policy.isRemindersEnabled());
    }
}
