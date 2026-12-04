package com.demo.cart.entity;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Who owns the cart. Stored inside the carts table as owner_type / owner_id. */
@Embeddable
public record CartOwner(
        @NotNull @Enumerated(EnumType.STRING) OwnerType ownerType,
        @NotBlank String ownerId) {
}
