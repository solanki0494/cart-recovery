package com.demo.reminder.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One dispatcher decision: SENT, or SUPPRESSED with a reason. */
@Entity
@Table(name = "notification")
public class Notification {

    public static final String SENT = "SENT";
    public static final String SUPPRESSED = "SUPPRESSED";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String cartId;
    private String userId;
    private int stage;
    private String status;
    private String reason;
    private String variant;
    private Instant createdAt;

    protected Notification() {        // required by JPA
    }

    public Notification(Journey journey, int stage, String status, String reason, Instant createdAt) {
        this.cartId = journey.getCartId();
        this.userId = journey.getUserId();
        this.stage = stage;
        this.status = status;
        this.reason = reason;
        this.variant = journey.getVariant();
        this.createdAt = createdAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
