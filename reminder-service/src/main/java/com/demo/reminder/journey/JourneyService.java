package com.demo.reminder.journey;

import com.demo.reminder.client.Assignment;
import com.demo.reminder.client.ExperimentClient;
import com.demo.reminder.client.Policy;
import com.demo.reminder.client.PolicyClient;
import com.demo.reminder.dispatcher.ReminderJobs;
import com.demo.reminder.dto.CartAbandonedEvent;
import com.demo.reminder.entity.Journey;
import com.demo.reminder.entity.JourneyStatus;
import com.demo.reminder.repository.JourneyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class JourneyService {

    private final JourneyRepository journeyRepository;
    private final PolicyClient policyClient;
    private final ExperimentClient experimentClient;
    private final ReminderJobs reminderJobs;
    private final Clock clock;

    public JourneyService(JourneyRepository journeyRepository, PolicyClient policyClient,
                          ExperimentClient experimentClient, ReminderJobs reminderJobs, Clock clock) {
        this.journeyRepository = journeyRepository;
        this.policyClient = policyClient;
        this.experimentClient = experimentClient;
        this.reminderJobs = reminderJobs;
        this.clock = clock;
    }

    /** Start or continue the cart's journey. Journey change and its next job commit together. */
    @Transactional
    public void onAbandoned(CartAbandonedEvent event) {
        Instant now = clock.instant();
        Journey journey = journeyRepository.findByCartId(event.cartId()).orElse(null);

        if (journey != null && journey.getCartVersion() >= event.cartVersion()) {
            return;                                               // duplicate or older event
        }

        if (journey == null || journey.getStatus() == JourneyStatus.INELIGIBLE) {
            if (journey == null) {
                journey = new Journey(event.cartId(), now);
            }
            if (event.isGuest()) {
                journey.markIneligible(event, now);               // no contact; starts once linked to a user
            } else {
                Policy policy = policyClient.current();
                Assignment assignment = experimentClient.assign(event.owner().ownerId());
                journey.begin(event, policy.version(), assignment, now);
                if (journey.getStatus() == JourneyStatus.ACTIVE) { // HOLDOUT: eligible but never reminded
                    reminderJobs.scheduleNext(journey, policy);
                }
            }
            journeyRepository.save(journey);
            return;
        }

        if (journey.canContinue()) {                              // re-abandoned: continue, never restart at stage 1
            journey.resume(event, now);
            reminderJobs.scheduleNext(journey, policyClient.version(journey.getPolicyVersion()));
        }
        // COMPLETED, CANCELLED, HOLDOUT: nothing more for this cart (customer-first)
    }
}
