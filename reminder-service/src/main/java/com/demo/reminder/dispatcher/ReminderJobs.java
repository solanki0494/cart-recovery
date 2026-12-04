package com.demo.reminder.dispatcher;

import com.demo.reminder.client.Policy;
import com.demo.reminder.dto.ReminderJob;
import com.demo.reminder.entity.Journey;
import com.demo.reminder.scheduler.JobScheduler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

/** Turns "journey X needs reminder N" into a job in the generic scheduler. */
@Component
public class ReminderJobs {

    public static final String TYPE = "REMINDER";

    private final JobScheduler jobScheduler;
    private final JsonMapper jsonMapper;

    public ReminderJobs(JobScheduler jobScheduler, JsonMapper jsonMapper) {
        this.jobScheduler = jobScheduler;
        this.jsonMapper = jsonMapper;
    }

    /** Schedules the journey's next stage at its policy time (last activity + offset). */
    public void scheduleNext(Journey journey, Policy policy) {
        scheduleAt(journey, policy.fireTime(journey.getLastActiveAt(), journey.getNextStage()));
    }

    /** Schedules the journey's next stage at a given time (e.g. after a cool-down). */
    public void scheduleAt(Journey journey, Instant fireAt) {
        ReminderJob job = new ReminderJob(journey.getCartId(), journey.getCartVersion(), journey.getNextStage());
        String key = "reminder:" + job.cartId() + ":v" + job.cartVersion() + ":s" + job.stage();
        jobScheduler.schedule(TYPE, key, fireAt, jsonMapper.writeValueAsString(job));
    }
}
