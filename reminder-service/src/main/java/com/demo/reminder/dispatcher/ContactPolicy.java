package com.demo.reminder.dispatcher;

import org.springframework.stereotype.Component;

/**
 * Stub for consent / contactability (a real system asks the user or consent service).
 * Demo rule: user ids starting with "optout-" have unsubscribed.
 */
@Component
public class ContactPolicy {

    public boolean canContact(String userId) {
        return !userId.startsWith("optout-");
    }
}
