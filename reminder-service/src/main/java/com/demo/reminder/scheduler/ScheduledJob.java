package com.demo.reminder.scheduler;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/** "Run job <key> of <type> at <fireAt>". Never updated: re-scheduling inserts a new row. */
@Entity
@Table(name = "scheduled_job")
public class ScheduledJob implements Persistable<JobId> {

    @EmbeddedId
    private JobId id;
    private String jobType;
    private String payload;
    private int attempts;

    @Transient
    private boolean isNew;

    protected ScheduledJob() {        // required by JPA
    }

    public ScheduledJob(Instant fireAt, String jobKey, String jobType, String payload, int attempts) {
        this.id = new JobId(fireAt, jobKey);
        this.jobType = jobType;
        this.payload = payload;
        this.attempts = attempts;
        this.isNew = true;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public JobId getId() { return id; }

    @Override
    public boolean isNew() { return isNew; }

    public String getJobKey() { return id.jobKey(); }
    public String getJobType() { return jobType; }
    public String getPayload() { return payload; }
    public int getAttempts() { return attempts; }
}
