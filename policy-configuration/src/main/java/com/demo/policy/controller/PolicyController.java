package com.demo.policy.controller;

import com.demo.policy.dto.PolicyRequest;
import com.demo.policy.dto.PolicyResponse;
import com.demo.policy.service.PolicyService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/policy")
public class PolicyController {

    private final PolicyService policyService;

    public PolicyController(PolicyService policyService) {
        this.policyService = policyService;
    }

    @GetMapping
    public PolicyResponse getCurrent() {
        return PolicyResponse.of(policyService.getCurrent());
    }

    @GetMapping("/versions/{version}")
    public PolicyResponse getVersion(@PathVariable int version) {
        return PolicyResponse.of(policyService.getVersion(version));
    }

    @PutMapping
    public PolicyResponse update(@Valid @RequestBody PolicyRequest request) {
        return PolicyResponse.of(policyService.update(request));
    }
}
