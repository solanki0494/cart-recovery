package com.demo.cart.dto;

import com.demo.cart.entity.Cart;
import com.demo.cart.entity.CartOwner;
import com.demo.cart.entity.CartStatus;

import java.time.Instant;

/** The event published to Kafka (stored as JSON in outbox.payload). */
public record CartEvent(
        String cartId,
        CartOwner owner,
        EventType type,
        CartStatus status,
        long version,         // consumers use it to ignore duplicate / old events
        Instant occurredAt) {

    public static CartEvent of(Cart cart, EventType type) {
        return new CartEvent(cart.getCartId(), cart.getOwner(), type, cart.getStatus(),
                cart.getVersion(), cart.getUpdatedAt());
    }
}
