package com.demo.experiment.dto;

import com.demo.experiment.entity.Assignment;

/**
 * experimentId and variant are null when no experiment is running (then everyone gets reminders).
 * So stopping an experiment is not a kill switch; that is remindersEnabled in policy-configuration.
 */
public record AssignmentResponse(
        String experimentId,
        String variant,
        boolean sendReminders) {

    public static AssignmentResponse of(Assignment assignment) {
        return new AssignmentResponse(assignment.getId().experimentId(), assignment.getVariant(),
                assignment.isSendReminders());
    }

    public static AssignmentResponse noExperiment() {
        return new AssignmentResponse(null, null, true);
    }
}
