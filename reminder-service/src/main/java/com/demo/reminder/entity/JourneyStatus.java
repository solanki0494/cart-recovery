package com.demo.reminder.entity;

public enum JourneyStatus {
    ACTIVE,       // a reminder job is waiting
    PAUSED,       // shopper came back; continues if the cart is abandoned again
    CANCELLED,    // purchased, cleared or opted out
    COMPLETED,    // all reminders done
    HOLDOUT,      // experiment control group: eligible, but never reminded
    INELIGIBLE    // guest (no contact); starts when the cart is linked to a user
}
