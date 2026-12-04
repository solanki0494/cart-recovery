package com.demo.cartactivity.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Current policy from policy-configuration, cached for 1 minute.
 * If the service is down we keep the last policy we got (or the default): detection never stops because of it.
 */
@Component
public class PolicyClient {

    private static final Logger log = LoggerFactory.getLogger(PolicyClient.class);
    private static final Duration REFRESH_EVERY = Duration.ofMinutes(1);

    private final RestClient restClient;
    private final Clock clock;
    private volatile Policy policy = Policy.DEFAULT;
    private volatile Instant fetchedAt = Instant.EPOCH;

    public PolicyClient(@Value("${app.policy-url}") String policyUrl, Clock clock) {
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(1));
        timeouts.setReadTimeout(Duration.ofSeconds(1));
        this.restClient = RestClient.builder().baseUrl(policyUrl).requestFactory(timeouts).build();
        this.clock = clock;
    }

    public Policy current() {
        Instant now = clock.instant();
        if (now.isAfter(fetchedAt.plus(REFRESH_EVERY))) {
            fetchedAt = now;
            try {
                policy = restClient.get().uri("/policy").retrieve().body(Policy.class);
            } catch (RestClientException e) {
                log.warn("policy-configuration unavailable, keeping policy version {}: {}", policy.version(), e.getMessage());
            }
        }
        return policy;
    }
}
