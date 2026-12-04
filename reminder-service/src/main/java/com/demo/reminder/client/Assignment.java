package com.demo.reminder.client;

/** experimentId null = not in an experiment (no experiment running, or experiment-engine was down). */
public record Assignment(String experimentId, String variant, boolean sendReminders) {

    public static final Assignment NOT_IN_EXPERIMENT = new Assignment(null, null, true);
}
