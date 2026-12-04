package com.demo.experiment.repository;

import com.demo.experiment.entity.Assignment;
import com.demo.experiment.entity.AssignmentId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssignmentRepository extends JpaRepository<Assignment, AssignmentId> {
}
