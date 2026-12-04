package com.demo.reminder.scheduler;

/**
 * Business logic plugs in here; the scheduler itself knows nothing about carts.
 * handle() runs inside the job's transaction: anything it writes (incl. new jobs) commits with the job's removal.
 * Throwing = the job is retried later (see JobScheduler.retryOrBury).
 */
public interface JobHandler {

    String type();

    void handle(ScheduledJob job);
}
