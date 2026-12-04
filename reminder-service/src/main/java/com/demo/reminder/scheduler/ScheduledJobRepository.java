package com.demo.reminder.scheduler;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface ScheduledJobRepository extends JpaRepository<ScheduledJob, JobId> {

    /** The oldest due job, read via the primary-key index. SKIP LOCKED: instances never take the same job. */
    @Query(value = """
            SELECT * FROM scheduled_job
             WHERE fire_at <= :now
             ORDER BY fire_at
             LIMIT 1
             FOR UPDATE SKIP LOCKED""", nativeQuery = true)
    Optional<ScheduledJob> claimOneDue(Instant now);

    @Modifying
    @Query("delete from ScheduledJob j where j.id.fireAt = :fireAt and j.id.jobKey = :jobKey")
    int deleteJob(Instant fireAt, String jobKey);
}
