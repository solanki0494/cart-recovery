package com.demo.experiment.controller;

import com.demo.experiment.dto.AssignmentRequest;
import com.demo.experiment.dto.AssignmentResponse;
import com.demo.experiment.service.ExperimentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExperimentController {

    private final ExperimentService experimentService;

    public ExperimentController(ExperimentService experimentService) {
        this.experimentService = experimentService;
    }

    /** Which group is this user in? Called once per abandoned cart by the reminder scheduler. */
    @PostMapping("/assignments")
    public AssignmentResponse assign(@Valid @RequestBody AssignmentRequest request) {
        return experimentService.assign(request.userId());
    }

    @PostMapping("/experiments/{experimentId}/stop")
    public ResponseEntity<Void> stop(@PathVariable String experimentId) {
        experimentService.stop(experimentId);
        return ResponseEntity.noContent().build();
    }
}
