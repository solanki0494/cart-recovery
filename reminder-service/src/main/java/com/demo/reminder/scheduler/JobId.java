package com.demo.reminder.scheduler;

import jakarta.persistence.Embeddable;

import java.time.Instant;

@Embeddable
public record JobId(Instant fireAt, String jobKey) {
}
