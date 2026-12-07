package com.demo.reminder.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Component
public class ExperimentClient {

    private static final Logger log = LoggerFactory.getLogger(ExperimentClient.class);

    private static final Duration MAX_WAIT = Duration.ofMinutes(5);

    private final RestClient restClient;
    private final Clock clock;
    private volatile Instant failingSince;                // null = the last call worked

    public ExperimentClient(@Value("${app.experiment-url}") String experimentUrl, Clock clock) {
        this.clock = clock;
        this.restClient = Http.client(experimentUrl);
    }

    /**
     * Short outage (restart, slow first call): throw, and Kafka retries the CartAbandoned every second. Guessing
     * right away could remind a holdout user.
     * Down for more than 5 minutes: remind anyway, but mark the journey "not in experiment", so it is left out of
     * the analysis instead of being counted as "reminded".
     */
    public Assignment assign(String userId) {
        try {
            Assignment assignment;
            try {
                assignment = call(userId);
            } catch (HttpClientErrorException.Conflict e) {
                // Two first-time requests for the same user (e.g. two carts abandoned together): the other one
                // won and stored the answer. Asking again returns it. Not an outage, so don't fall back.
                assignment = call(userId);
            }
            failingSince = null;
            return assignment;
        } catch (RestClientException e) {
            Instant now = clock.instant();
            Instant since = failingSince;
            if (since == null) {
                since = now;
                failingSince = now;
            }
            if (now.isBefore(since.plus(MAX_WAIT))) {
                throw e;
            }
            log.warn("experiment-engine unavailable since {}, user {} not in experiment", since, userId);
            return Assignment.NOT_IN_EXPERIMENT;
        }
    }

    private Assignment call(String userId) {
        return restClient.post().uri("/assignments").body(Map.of("userId", userId)).retrieve().body(Assignment.class);
    }
}
