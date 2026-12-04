package com.demo.cart.entity;

import com.demo.cart.exception.InvalidCartStateException;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "carts")
public class Cart {

    @Id
    private String cartId;

    @Embedded
    private CartOwner owner;

    @Enumerated(EnumType.STRING)
    private CartStatus status;

    @Version                      // JPA increments it on every update; we also use it as the event version
    private Long version;

    private Instant updatedAt;

    protected Cart() {            // required by JPA
    }

    public Cart(String cartId, CartOwner owner, Instant now) {
        this.cartId = cartId;
        this.owner = owner;
        this.status = CartStatus.ACTIVE;
        this.updatedAt = now;
    }

    /** Any item change (add / update / remove) keeps the cart active and resets its activity time. */
    public void changeItems(Instant now) {
        changeStatus(CartStatus.ACTIVE, now);
    }

    public void checkout(Instant now) {
        changeStatus(CartStatus.PURCHASED, now);
    }

    public void clear(Instant now) {
        changeStatus(CartStatus.CLEARED, now);
    }

    /** Guest logs in: the cart is merged into the user (never discarded). */
    public void linkUser(String userId, Instant now) {
        if (owner.ownerType() != OwnerType.GUEST) {
            throw new InvalidCartStateException("cart " + cartId + " already belongs to a user");
        }
        ensureNotPurchased();
        this.owner = new CartOwner(OwnerType.USER, userId);
        this.updatedAt = now;
    }

    private void changeStatus(CartStatus newStatus, Instant now) {
        ensureNotPurchased();
        this.status = newStatus;
        this.updatedAt = now;
    }

    private void ensureNotPurchased() {
        if (status == CartStatus.PURCHASED) {
            throw new InvalidCartStateException("cart " + cartId + " is already purchased");
        }
    }

    public String getCartId() { return cartId; }
    public CartOwner getOwner() { return owner; }
    public CartStatus getStatus() { return status; }
    public Long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }
}
