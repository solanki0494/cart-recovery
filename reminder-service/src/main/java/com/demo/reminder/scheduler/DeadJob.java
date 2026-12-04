package com.demo.reminder.scheduler;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A job that kept failing. Replay = insert it back into scheduled_job. */
@Entity
@Table(name = "dead_job")
public class DeadJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String jobKey;
    private String jobType;
    private String payload;
    private int attempts;
    private String error;
    private Instant failedAt;

    protected DeadJob() {             // required by JPA
    }

    public DeadJob(ScheduledJob job, String error, Instant failedAt) {
        this.jobKey = job.getJobKey();
        this.jobType = job.getJobType();
        this.payload = job.getPayload();
        this.attempts = job.getAttempts() + 1;
        this.error = error;
        this.failedAt = failedAt;
    }
}
