package com.demo.reminder.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** The scheduler's API: "run this at T". Call it inside your transaction; the job commits with your data. */
@Component
public class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);

    private final ScheduledJobRepository jobRepository;
    private final DeadJobRepository deadJobRepository;
    private final Clock clock;
    private final Duration retryDelay;
    private final int maxAttempts;

    public JobScheduler(ScheduledJobRepository jobRepository, DeadJobRepository deadJobRepository, Clock clock,
                        @Value("${app.scheduler.retry-delay}") Duration retryDelay,
                        @Value("${app.scheduler.max-attempts}") int maxAttempts) {
        this.jobRepository = jobRepository;
        this.deadJobRepository = deadJobRepository;
        this.clock = clock;
        this.retryDelay = retryDelay;
        this.maxAttempts = maxAttempts;
    }

    /** A time in the past (replaying old events) becomes "now": old days may no longer have a partition. */
    public void schedule(String jobType, String jobKey, Instant fireAt, String payload) {
        Instant now = clock.instant();
        jobRepository.save(new ScheduledJob(fireAt.isBefore(now) ? now : fireAt, jobKey, jobType, payload, 0));
    }

    /** The handler threw: try again after retry-delay, or move the job to dead_job after max-attempts. */
    void retryOrBury(ScheduledJob job, RuntimeException error) {
        if (jobRepository.deleteJob(job.getId().fireAt(), job.getJobKey()) == 0) {
            return;                                    // already taken care of by another instance
        }
        Instant now = clock.instant();
        if (job.getAttempts() + 1 < maxAttempts) {
            jobRepository.save(new ScheduledJob(now.plus(retryDelay), job.getJobKey(), job.getJobType(),
                    job.getPayload(), job.getAttempts() + 1));
            log.warn("job {} failed (attempt {}), retry in {}: {}", job.getJobKey(), job.getAttempts() + 1, retryDelay, error.toString());
        } else {
            deadJobRepository.save(new DeadJob(job, error.toString(), now));
            log.error("job {} failed {} times, moved to dead_job: {}", job.getJobKey(), maxAttempts, error.toString());
        }
    }
}
