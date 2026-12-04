package com.demo.reminder.dto;

import java.time.Instant;

/**
 * Published to topic reminder-send: "send reminder <stage> for this cart now".
 * Read by the sender (package sender): it picks the channel from variant and passes idempotencyKey to the provider.
 */
public record ReminderSendEvent(
        String idempotencyKey,
        String cartId,
        String userId,
        int stage,
        String experimentId,
        String variant,
        long cartVersion,
        int policyVersion,
        Instant sentAt) {
}
