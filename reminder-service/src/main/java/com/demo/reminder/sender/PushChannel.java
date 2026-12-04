package com.demo.reminder.sender;

import com.demo.reminder.dto.ReminderSendEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Mock: the brief says not to implement the actual send, so it only logs. */
@Component
public class PushChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(PushChannel.class);

    @Override
    public Channel channel() {
        return Channel.PUSH;
    }

    @Override
    public void send(ReminderSendEvent event) {
        log.info("[PUSH] would send reminder {} for cart {} to user {} (variant {}, key {})",
                event.stage(), event.cartId(), event.userId(), event.variant(), event.idempotencyKey());
    }
}
