package com.demo.experiment.dto;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /assignments, e.g. {"userId": "u-1"} */
public record AssignmentRequest(@NotBlank String userId) {
}
