package com.demo.experiment.service;

import com.demo.experiment.dto.AssignmentResponse;
import com.demo.experiment.entity.Assignment;
import com.demo.experiment.entity.AssignmentId;
import com.demo.experiment.entity.Experiment;
import com.demo.experiment.entity.ExperimentStatus;
import com.demo.experiment.exception.ExperimentNotFoundException;
import com.demo.experiment.repository.AssignmentRepository;
import com.demo.experiment.repository.ExperimentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

@Service
public class ExperimentService {

    private final ExperimentRepository experimentRepository;
    private final AssignmentRepository assignmentRepository;
    private final Clock clock;

    public ExperimentService(ExperimentRepository experimentRepository, AssignmentRepository assignmentRepository,
                             Clock clock) {
        this.experimentRepository = experimentRepository;
        this.assignmentRepository = assignmentRepository;
        this.clock = clock;
    }

    /** Returns the user's saved assignment, or picks one and saves it (first answer wins forever). */
    @Transactional
    public AssignmentResponse assign(String userId) {
        Optional<Experiment> running = experimentRepository.findFirstByStatus(ExperimentStatus.RUNNING);
        if (running.isEmpty()) {
            return AssignmentResponse.noExperiment();
        }
        Experiment experiment = running.get();
        AssignmentId id = new AssignmentId(experiment.getExperimentId(), userId);

        Assignment assignment = assignmentRepository.findById(id)
                .orElseGet(() -> assignmentRepository.save(
                        new Assignment(id, experiment.pickVariant(userId), clock.instant())));
        return AssignmentResponse.of(assignment);
    }

    @Transactional
    public void stop(String experimentId) {
        Experiment experiment = experimentRepository.findById(experimentId)
                .orElseThrow(() -> new ExperimentNotFoundException(experimentId));
        experiment.stop();                  // saved automatically when the transaction commits
    }
}
