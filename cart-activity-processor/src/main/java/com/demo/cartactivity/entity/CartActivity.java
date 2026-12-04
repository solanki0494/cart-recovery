package com.demo.cartactivity.entity;

import com.demo.cartactivity.dto.CartEvent;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/**
 * Implements Persistable so saveAll() knows which rows are new and INSERTs them directly.
 * Without it, Spring Data would SELECT each row first to check whether it exists.
 */
@Entity
@Table(name = "cart_activity")
public class CartActivity implements Persistable<String> {

    @Id
    private String cartId;
    private String ownerType;
    private String ownerId;
    private long version;
    private Instant lastActiveAt;
    private String status;
    private boolean timerPending;   // true = this cart has exactly one row in abandonment_timer

    @Transient
    private boolean isNew;

    protected CartActivity() {      // required by JPA
    }

    public CartActivity(CartEvent event) {
        this.cartId = event.cartId();
        this.isNew = true;
        update(event);
    }

    public void update(CartEvent event) {
        this.ownerType = event.owner().ownerType();      // changes when a guest logs in
        this.ownerId = event.owner().ownerId();
        this.version = event.version();
        this.lastActiveAt = event.occurredAt();
        this.status = event.status();
    }

    /** ACTIVE cart without a timer: a new idle period starts, so it needs one. Later edits don't add more (debounce). */
    public boolean needsTimer() {
        return isActive() && !timerPending;
    }

    public void timerArmed() {
        this.timerPending = true;
    }

    /** The timer fired and was not re-armed (cart abandoned, purchased or cleared). The next event arms a new one. */
    public void timerDone() {
        this.timerPending = false;
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {           // loaded from or saved to the DB: no longer new
        this.isNew = false;
    }

    @Override
    public String getId() {
        return cartId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public String getCartId() {
        return cartId;
    }

    public long getVersion() {
        return version;
    }

    public Instant getLastActiveAt() {
        return lastActiveAt;
    }

    public String getOwnerType() {
        return ownerType;
    }

    public String getOwnerId() {
        return ownerId;
    }
}
