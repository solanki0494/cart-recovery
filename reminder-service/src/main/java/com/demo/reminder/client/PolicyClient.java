package com.demo.reminder.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * current(): the policy for NEW journeys (asked every time; falls back to the last one seen, then the default).
 * version(v): the policy of an EXISTING journey. Versions never change, so they are cached forever.
 */
@Component
public class PolicyClient {

    private static final Logger log = LoggerFactory.getLogger(PolicyClient.class);

    private final RestClient restClient;
    private final Map<Integer, Policy> versions = new ConcurrentHashMap<>();
    private volatile Policy lastCurrent = Policy.DEFAULT;

    public PolicyClient(@Value("${app.policy-url}") String policyUrl) {
        this.restClient = Http.client(policyUrl);
        versions.put(0, Policy.DEFAULT);
    }

    public Policy current() {
        try {
            lastCurrent = restClient.get().uri("/policy").retrieve().body(Policy.class);
            versions.put(lastCurrent.version(), lastCurrent);
        } catch (RestClientException e) {
            log.warn("policy-configuration unavailable, using policy version {}", lastCurrent.version());
        }
        return lastCurrent;
    }

    public Policy version(int version) {
        return versions.computeIfAbsent(version,
                v -> restClient.get().uri("/policy/versions/{v}", v).retrieve().body(Policy.class));
    }
}
