package com.demo.reminder.sender;

import com.demo.reminder.dto.ReminderSendEvent;

/**
 * Strategy: one implementation per channel. Adding SMS = one new class, nothing else changes.
 * A real implementation would load the first name + current cart items, render the versioned template
 * for the variant, and call its provider with event.idempotencyKey() so a redelivery isn't sent twice.
 */
public interface NotificationChannel {

    Channel channel();

    void send(ReminderSendEvent event);
}
