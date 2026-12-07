package com.demo.reminder.sender;

import com.demo.reminder.client.CartClient;
import com.demo.reminder.client.CartView;
import com.demo.reminder.client.PolicyClient;
import com.demo.reminder.dto.ReminderSendEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Stand-in for the separate notification-sender service: consumes reminder-send and hands each
 * reminder to the channel strategy. Own consumer group, so it reads the topic independently.
 *
 * The dispatcher already checked the cart, but the event may have waited in the outbox or in Kafka since then
 * (outage, lag). So check again right before the send: too old, reminders off, or cart changed = drop.
 */
@Component
public class ReminderSender {

    private static final Logger log = LoggerFactory.getLogger(ReminderSender.class);

    private final Map<Channel, NotificationChannel> channels = new EnumMap<>(Channel.class);
    private final CartClient cartClient;
    private final PolicyClient policyClient;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final Duration maxAge;

    public ReminderSender(List<NotificationChannel> channelList, CartClient cartClient, PolicyClient policyClient,
                          JsonMapper jsonMapper, Clock clock, @Value("${app.sender.max-age}") Duration maxAge) {
        for (NotificationChannel channel : channelList) {
            channels.put(channel.channel(), channel);
        }
        this.cartClient = cartClient;
        this.policyClient = policyClient;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.maxAge = maxAge;
    }

    @KafkaListener(topics = "${app.send-topic}", groupId = "notification-sender")
    public void onMessage(String value) {
        ReminderSendEvent event = jsonMapper.readValue(value, ReminderSendEvent.class);
        String dropReason = dropReason(event);
        if (dropReason != null) {
            log.warn("dropped reminder {}: {}", event.idempotencyKey(), dropReason);
            return;
        }
        channels.get(Channel.forVariant(event.variant())).send(event);
    }

    /** Null = still right to send. Throws if cart-service is down: Kafka retries until it answers or the event is too old. */
    private String dropReason(ReminderSendEvent event) {
        if (clock.instant().isAfter(event.sentAt().plus(maxAge))) {
            return "TOO_OLD";
        }
        if (!policyClient.current().remindersEnabled()) {
            return "REMINDERS_OFF";
        }
        CartView cart = cartClient.get(event.cartId());
        if (cart == null || !cart.isActive()) {
            return cart == null ? "CART_GONE" : cart.status();
        }
        return cart.version() > event.cartVersion() ? "RESUMED" : null;
    }
}
