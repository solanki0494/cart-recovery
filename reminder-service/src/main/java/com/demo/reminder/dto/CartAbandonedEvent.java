package com.demo.reminder.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** From topic cart-abandoned (published by the abandonment detector). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CartAbandonedEvent(
        String cartId,
        Owner owner,
        long cartVersion,
        Instant lastActiveAt,
        Instant abandonedAt) {

    public record Owner(String ownerType, String ownerId) {
    }

    public boolean isGuest() {
        return !"USER".equals(owner.ownerType());
    }
}
