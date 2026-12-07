package com.demo.policy.service;

import com.demo.policy.dto.PolicyRequest;
import com.demo.policy.entity.Policy;
import com.demo.policy.exception.InvalidPolicyException;
import com.demo.policy.exception.PolicyNotFoundException;
import com.demo.policy.repository.PolicyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Service
public class PolicyService {

    /** The timer and job tables have daily partitions for the next 8 days; a later reminder would have no partition. */
    private static final Duration MAX_OFFSET = Duration.ofDays(7);

    private final PolicyRepository policyRepository;
    private final Clock clock;

    public PolicyService(PolicyRepository policyRepository, Clock clock) {
        this.policyRepository = policyRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Policy getCurrent() {
        return policyRepository.findTopByOrderByVersionDesc()
                .orElseThrow(() -> new PolicyNotFoundException("no policy configured"));
    }

    @Transactional(readOnly = true)
    public Policy getVersion(int version) {
        return policyRepository.findById(version)
                .orElseThrow(() -> new PolicyNotFoundException("policy version " + version + " not found"));
    }

    /** Never edits an existing version: saves the request as current version + 1. */
    @Transactional
    public Policy update(PolicyRequest request) {
        validate(request.inactivityWindow(), request.reminderOffsets());
        Policy current = getCurrent();
        boolean remindersEnabled = request.remindersEnabled() != null
                ? request.remindersEnabled() : current.isRemindersEnabled();
        return policyRepository.save(
                new Policy(current.getVersion() + 1, request.inactivityWindow(), request.reminderOffsets(),
                        remindersEnabled, clock.instant()));
    }

    private void validate(Duration window, List<Duration> offsets) {
        if (window.isNegative() || window.isZero()) {
            throw new InvalidPolicyException("inactivityWindow must be positive");
        }
        for (int i = 0; i < offsets.size(); i++) {
            if (offsets.get(i).compareTo(window) < 0) {
                throw new InvalidPolicyException("reminder " + offsets.get(i) + " is before the cart is abandoned (" + window + ")");
            }
            if (offsets.get(i).compareTo(MAX_OFFSET) > 0) {
                throw new InvalidPolicyException("reminder " + offsets.get(i) + " is later than the maximum (" + MAX_OFFSET + ")");
            }
            if (i > 0 && offsets.get(i).compareTo(offsets.get(i - 1)) <= 0) {
                throw new InvalidPolicyException("reminderOffsets must be strictly increasing");
            }
        }
    }
}
