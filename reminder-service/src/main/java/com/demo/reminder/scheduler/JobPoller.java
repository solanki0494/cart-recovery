package com.demo.reminder.scheduler;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every few seconds: run every due job, one transaction per job (a failing job never blocks the others).
 * Jobs run on several threads at once (a job mostly waits on the DB and on cart-service, so threads add throughput).
 * Safe on many threads and many instances: SKIP LOCKED hands each job to exactly one of them.
 */
@Component
public class JobPoller {

    private static final int MAX_JOBS_PER_THREAD_PER_RUN = 1000;

    private final ScheduledJobRepository jobRepository;
    private final JobScheduler jobScheduler;
    private final Map<String, JobHandler> handlers;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final int threads;
    private final ExecutorService workers;

    public JobPoller(ScheduledJobRepository jobRepository, JobScheduler jobScheduler, List<JobHandler> handlers,
                     TransactionTemplate transaction, Clock clock, @Value("${app.scheduler.threads}") int threads) {
        this.jobRepository = jobRepository;
        this.jobScheduler = jobScheduler;
        this.handlers = handlers.stream().collect(Collectors.toMap(JobHandler::type, Function.identity()));
        this.transaction = transaction;
        this.clock = clock;
        this.threads = threads;
        this.workers = Executors.newFixedThreadPool(threads, Thread.ofPlatform().name("job-worker-", 1).factory());
    }

    /** Start every worker thread and wait until all of them find nothing due (or hit their limit). */
    @Scheduled(fixedDelayString = "${app.scheduler.interval}")
    public void runDueJobs() throws InterruptedException {
        Callable<Void> drain = () -> {
            for (int i = 0; i < MAX_JOBS_PER_THREAD_PER_RUN && runOne(); i++) {
                // keep going while there are due jobs
            }
            return null;
        };
        workers.invokeAll(Collections.nCopies(threads, drain));
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }

    /** Returns false when nothing is due. */
    boolean runOne() {
        ScheduledJob[] claimed = new ScheduledJob[1];
        try {
            return Boolean.TRUE.equals(transaction.execute(status -> {
                ScheduledJob job = jobRepository.claimOneDue(clock.instant()).orElse(null);
                if (job == null) {
                    return false;
                }
                claimed[0] = job;
                jobRepository.delete(job);                      // "fired": committed only together with the handler's work
                handlers.get(job.getJobType()).handle(job);
                return true;
            }));
        } catch (RuntimeException e) {
            if (claimed[0] == null) {
                throw e;                                        // couldn't even read the table (DB down): next run
            }
            transaction.executeWithoutResult(status -> jobScheduler.retryOrBury(claimed[0], e));
            return true;
        }
    }
}
