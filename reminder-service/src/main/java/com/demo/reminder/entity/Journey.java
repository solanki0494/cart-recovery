package com.demo.reminder.entity;

import com.demo.reminder.client.Assignment;
import com.demo.reminder.dto.CartAbandonedEvent;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** The reminder journey of one cart. Only the NEXT reminder exists as a job (a chain, not 3 jobs upfront). */
@Entity
@Table(name = "journey")
public class Journey {

    @Id
    private String cartId;
    private String userId;
    private long cartVersion;
    private Instant lastActiveAt;
    @Enumerated(EnumType.STRING)
    private JourneyStatus status;
    private int nextStage;
    private int policyVersion;
    private String experimentId;
    private String variant;
    private Instant createdAt;
    private Instant updatedAt;

    protected Journey() {             // required by JPA
    }

    public Journey(String cartId, Instant now) {
        this.cartId = cartId;
        this.createdAt = now;
    }

    public void markIneligible(CartAbandonedEvent event, Instant now) {
        takeIdlePeriod(event, now);
        this.userId = event.owner().ownerId();
        this.status = JourneyStatus.INELIGIBLE;
    }

    /** First abandonment of an identified user's cart. Holdout = eligible but never reminded. */
    public void begin(CartAbandonedEvent event, int policyVersion, Assignment assignment, Instant now) {
        takeIdlePeriod(event, now);
        this.userId = event.owner().ownerId();
        this.policyVersion = policyVersion;
        this.experimentId = assignment.experimentId();
        this.variant = assignment.variant();
        this.nextStage = 1;
        this.status = assignment.sendReminders() ? JourneyStatus.ACTIVE : JourneyStatus.HOLDOUT;
    }

    /** Re-abandoned: continue at the next stage, never restart at stage 1. */
    public void resume(CartAbandonedEvent event, Instant now) {
        takeIdlePeriod(event, now);
        this.status = JourneyStatus.ACTIVE;
    }

    private void takeIdlePeriod(CartAbandonedEvent event, Instant now) {
        this.cartVersion = event.cartVersion();
        this.lastActiveAt = event.lastActiveAt();
        this.updatedAt = now;
    }

    /** Is this journey still waiting for exactly this job? Otherwise the job is stale and is dropped. */
    public boolean isWaitingFor(long cartVersion, int stage) {
        return status == JourneyStatus.ACTIVE && this.cartVersion == cartVersion && this.nextStage == stage;
    }

    public boolean canContinue() {
        return status == JourneyStatus.ACTIVE || status == JourneyStatus.PAUSED;
    }

    public void skipTo(int stage) {
        this.nextStage = stage;
    }

    /** Moves to the next stage. Returns false when there is none (journey completed). */
    public boolean advance(int stages, Instant now) {
        this.nextStage++;
        this.updatedAt = now;
        if (nextStage > stages) {
            this.status = JourneyStatus.COMPLETED;
            return false;
        }
        return true;
    }

    public void cancel(Instant now) {
        this.status = JourneyStatus.CANCELLED;
        this.updatedAt = now;
    }

    public void pause(Instant now) {
        this.status = JourneyStatus.PAUSED;
        this.updatedAt = now;
    }

    public String getCartId() { return cartId; }
    public String getUserId() { return userId; }
    public long getCartVersion() { return cartVersion; }
    public Instant getLastActiveAt() { return lastActiveAt; }
    public JourneyStatus getStatus() { return status; }
    public int getNextStage() { return nextStage; }
    public int getPolicyVersion() { return policyVersion; }
    public String getExperimentId() { return experimentId; }
    public String getVariant() { return variant; }
}
