package com.demo.experiment.entity;

import jakarta.persistence.Embeddable;

/** Primary key of an assignment: one row per user per experiment. */
@Embeddable
public record AssignmentId(String experimentId, String userId) {
}
