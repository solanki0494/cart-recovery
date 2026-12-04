package com.demo.cartactivity.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** The part of the cart-service event this service needs. Other fields (e.g. type) are ignored. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CartEvent(
        String cartId,
        Owner owner,
        String status,
        long version,
        Instant occurredAt) {

    public record Owner(String ownerType, String ownerId) {
    }

    public boolean hasRequiredFields() {
        return cartId != null && status != null && occurredAt != null
                && owner != null && owner.ownerType() != null && owner.ownerId() != null;
    }
}
