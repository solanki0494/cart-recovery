package com.demo.cartactivity.job;

import com.demo.cartactivity.repository.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

/**
 * Debezium reads outbox rows from the WAL right after commit, so the rows themselves are not needed
 * afterwards. Keep one day (handy for debugging), delete the rest every hour.
 * The publication is insert-only, so these deletes are not sent to Kafka.
 */
@Component
public class OutboxCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(OutboxCleanupJob.class);
    private static final Duration KEEP = Duration.ofDays(1);

    private final OutboxRepository outboxRepository;
    private final Clock clock;

    public OutboxCleanupJob(OutboxRepository outboxRepository, Clock clock) {
        this.outboxRepository = outboxRepository;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1H")
    @Transactional
    public void deleteOldRows() {
        int deleted = outboxRepository.deleteCreatedBefore(clock.instant().minus(KEEP));
        log.info("deleted {} outbox rows older than {}", deleted, KEEP);
    }
}
