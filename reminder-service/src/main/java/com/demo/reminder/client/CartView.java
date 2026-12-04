package com.demo.reminder.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The two fields of the real cart the dispatcher needs. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CartView(String status, long version) {

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }
}
