package com.demo.experiment.repository;

import com.demo.experiment.entity.Experiment;
import com.demo.experiment.entity.ExperimentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ExperimentRepository extends JpaRepository<Experiment, String> {

    Optional<Experiment> findFirstByStatus(ExperimentStatus status);
}
