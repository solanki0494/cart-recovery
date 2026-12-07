package com.demo.reminder.dispatcher;

import com.demo.reminder.client.CartClient;
import com.demo.reminder.client.CartView;
import com.demo.reminder.client.Policy;
import com.demo.reminder.client.PolicyClient;
import com.demo.reminder.dto.ReminderJob;
import com.demo.reminder.dto.ReminderSendEvent;
import com.demo.reminder.entity.Journey;
import com.demo.reminder.entity.Notification;
import com.demo.reminder.entity.OutboxEvent;
import com.demo.reminder.repository.JourneyRepository;
import com.demo.reminder.repository.NotificationRepository;
import com.demo.reminder.repository.OutboxRepository;
import com.demo.reminder.scheduler.JobHandler;
import com.demo.reminder.scheduler.ScheduledJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Runs when a reminder job is due and answers "should this still fire?".
 * Everything happens in the job's transaction: decision row + outbox row + next job commit together
 * (the reminder is marked FIRED only together with its publish).
 */
@Component
public class ReminderDispatcher implements JobHandler {

    private final JourneyRepository journeyRepository;
    private final NotificationRepository notificationRepository;
    private final OutboxRepository outboxRepository;
    private final CartClient cartClient;
    private final PolicyClient policyClient;
    private final ContactPolicy contactPolicy;
    private final ReminderJobs reminderJobs;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final Duration coolDown;
    private final int dailyCap;

    public ReminderDispatcher(JourneyRepository journeyRepository, NotificationRepository notificationRepository,
                              OutboxRepository outboxRepository, CartClient cartClient, PolicyClient policyClient,
                              ContactPolicy contactPolicy, ReminderJobs reminderJobs, JsonMapper jsonMapper, Clock clock,
                              @Value("${app.reminders.cool-down}") Duration coolDown,
                              @Value("${app.reminders.daily-cap}") int dailyCap) {
        this.journeyRepository = journeyRepository;
        this.notificationRepository = notificationRepository;
        this.outboxRepository = outboxRepository;
        this.cartClient = cartClient;
        this.policyClient = policyClient;
        this.contactPolicy = contactPolicy;
        this.reminderJobs = reminderJobs;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.coolDown = coolDown;
        this.dailyCap = dailyCap;
    }

    @Override
    public String type() {
        return ReminderJobs.TYPE;
    }

    @Override
    public void handle(ScheduledJob scheduledJob) {
        ReminderJob job = jsonMapper.readValue(scheduledJob.getPayload(), ReminderJob.class);
        Journey journey = journeyRepository.findByCartId(job.cartId()).orElse(null);
        if (journey == null || !journey.isWaitingFor(job.cartVersion(), job.stage())) {
            return;                                   // stale job (journey moved on / cancelled): drop it
        }
        Instant now = clock.instant();
        Policy policy = policyClient.version(journey.getPolicyVersion());

        // 1. Source of truth. Throws if cart-service is down -> the scheduler retries this job later.
        CartView cart = cartClient.get(job.cartId());
        if (cart == null || !cart.isActive()) {
            suppress(journey, job.stage(), cart == null ? "CART_GONE" : cart.status(), now);
            journey.cancel(now);                      // bought or cleared: the chain stops here
            return;
        }
        if (cart.version() > journey.getCartVersion()) {
            suppress(journey, job.stage(), "RESUMED", now);
            journey.pause(now);                       // shopper is back; a new CartAbandoned continues the journey
            return;
        }

        // 2. Consent.
        if (!contactPolicy.canContact(journey.getUserId())) {
            suppress(journey, job.stage(), "OPTED_OUT", now);
            journey.cancel(now);
            return;
        }

        // 3. Late (backlog): if the next stage is already due as well, skip this one instead of sending both.
        int stage = job.stage();
        while (stage < policy.stages() && !now.isBefore(policy.fireTime(journey.getLastActiveAt(), stage + 1))) {
            suppress(journey, stage, "SKIPPED_LATE", now);
            stage++;
        }
        journey.skipTo(stage);

        // 4. Cool-down: at most one reminder per user per cool-down period, across all their carts.
        //    Lock the user first: jobs run in parallel, and two carts of one user must not both pass steps 4 and 5.
        notificationRepository.lockUser(journey.getUserId());
        Instant lastSent = notificationRepository.findTopByUserIdAndStatusOrderByCreatedAtDesc(
                journey.getUserId(), Notification.SENT).map(Notification::getCreatedAt).orElse(null);
        if (lastSent != null && now.isBefore(lastSent.plus(coolDown))) {
            reminderJobs.scheduleAt(journey, lastSent.plus(coolDown));     // try again when allowed
            return;
        }

        // 5. Kill switch (current policy, not the journey's version: it must stop running journeys too),
        //    daily cap, then send (at most once per cart and stage).
        long sentToday = notificationRepository.countByUserIdAndStatusAndCreatedAtAfter(
                journey.getUserId(), Notification.SENT, now.minus(Duration.ofDays(1)));
        if (!policyClient.current().remindersEnabled()) {
            suppress(journey, stage, "REMINDERS_OFF", now);
        } else if (sentToday >= dailyCap) {
            suppress(journey, stage, "CAPPED", now);
        } else if (!notificationRepository.existsByCartIdAndStageAndStatus(journey.getCartId(), stage, Notification.SENT)) {
            send(journey, stage, now);
        }

        // 6. Chain: schedule the next reminder, or finish.
        if (journey.advance(policy.stages(), now)) {
            reminderJobs.scheduleNext(journey, policy);
        }
    }

    private void send(Journey journey, int stage, Instant now) {
        notificationRepository.save(new Notification(journey, stage, Notification.SENT, null, now));
        ReminderSendEvent event = new ReminderSendEvent(journey.getCartId() + ":" + stage, journey.getCartId(),
                journey.getUserId(), stage, journey.getExperimentId(), journey.getVariant(), journey.getCartVersion(),
                journey.getPolicyVersion(), now);
        outboxRepository.save(new OutboxEvent("reminder-send", journey.getCartId(), "REMINDER_SEND",
                jsonMapper.writeValueAsString(event), now));
    }

    private void suppress(Journey journey, int stage, String reason, Instant now) {
        notificationRepository.save(new Notification(journey, stage, Notification.SUPPRESSED, reason, now));
    }
}
