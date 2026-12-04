package com.demo.cartactivity.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/** "Check cart X at time T". Never updated: re-arming deletes this row and inserts a new one. */
@Entity
@Table(name = "abandonment_timer")
public class AbandonmentTimer implements Persistable<TimerId> {

    @EmbeddedId
    private TimerId id;

    @Transient
    private boolean isNew;

    protected AbandonmentTimer() {      // required by JPA
    }

    public AbandonmentTimer(String cartId, Instant dueAt) {
        this.id = new TimerId(dueAt, cartId);
        this.isNew = true;               // INSERT directly, no SELECT first
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public TimerId getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public String getCartId() {
        return id.cartId();
    }
}
