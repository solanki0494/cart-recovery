package com.demo.cartactivity.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Duration;

/** The part of the policy this service needs. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Policy(int version, Duration inactivityWindow) {

    /** Used until policy-configuration has answered once (version 0 = built-in default). */
    public static final Policy DEFAULT = new Policy(0, Duration.ofMinutes(30));
}
