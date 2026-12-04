package com.demo.experiment.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "assignment")
public class Assignment {

    @EmbeddedId
    private AssignmentId id;
    private String variant;
    private boolean sendReminders;
    private Instant assignedAt;

    protected Assignment() {          // required by JPA
    }

    public Assignment(AssignmentId id, Variant variant, Instant assignedAt) {
        this.id = id;
        this.variant = variant.getName();
        this.sendReminders = variant.isSendReminders();
        this.assignedAt = assignedAt;
    }

    public AssignmentId getId() { return id; }
    public String getVariant() { return variant; }
    public boolean isSendReminders() { return sendReminders; }
}
