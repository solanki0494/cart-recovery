package com.demo.cartactivity.dto;

import com.demo.cartactivity.entity.CartActivity;

import java.time.Instant;

/**
 * Published to topic cart-abandoned (key = cartId).
 * cartId + cartVersion is the idempotency key: one idle period always has the same version.
 */
public record CartAbandonedEvent(
        String cartId,
        CartEvent.Owner owner,
        long cartVersion,
        Instant lastActiveAt,
        Instant abandonedAt,
        int policyVersion) {

    public static CartAbandonedEvent of(CartActivity cart, Instant abandonedAt, int policyVersion) {
        return new CartAbandonedEvent(cart.getCartId(), new CartEvent.Owner(cart.getOwnerType(), cart.getOwnerId()),
                cart.getVersion(), cart.getLastActiveAt(), abandonedAt, policyVersion);
    }
}
