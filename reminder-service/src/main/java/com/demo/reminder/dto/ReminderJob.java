package com.demo.reminder.dto;

/** Payload of a REMINDER job in the generic scheduler. */
public record ReminderJob(String cartId, long cartVersion, int stage) {
}
