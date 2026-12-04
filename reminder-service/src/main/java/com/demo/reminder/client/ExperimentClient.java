package com.demo.reminder.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

@Component
public class ExperimentClient {

    private static final Logger log = LoggerFactory.getLogger(ExperimentClient.class);

    private final RestClient restClient;

    public ExperimentClient(@Value("${app.experiment-url}") String experimentUrl) {
        this.restClient = Http.client(experimentUrl);
    }

    /**
     * If experiment-engine is down we still remind, but the journey is marked "not in experiment",
     * so it is left out of the analysis instead of being counted as "reminded" (that would bias the result).
     */
    public Assignment assign(String userId) {
        try {
            try {
                return call(userId);
            } catch (HttpClientErrorException.Conflict e) {
                // Two first-time requests for the same user (e.g. two carts abandoned together): the other one
                // won and stored the answer. Asking again returns it. Not an outage, so don't fall back.
                return call(userId);
            }
        } catch (RestClientException e) {
            log.warn("experiment-engine unavailable, user {} not in experiment", userId);
            return Assignment.NOT_IN_EXPERIMENT;
        }
    }

    private Assignment call(String userId) {
        return restClient.post().uri("/assignments").body(Map.of("userId", userId)).retrieve().body(Assignment.class);
    }
}
