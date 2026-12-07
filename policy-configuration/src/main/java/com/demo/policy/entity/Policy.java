package com.demo.policy.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** One version of the abandonment policy. Durations are stored as ISO-8601 text, e.g. "PT30M". */
@Entity
@Table(name = "policy")
public class Policy {

    @Id
    private int version;
    private String inactivityWindow;
    private String reminderOffsets;   // "PT30M,PT1H,PT24H"
    private boolean remindersEnabled; // kill switch: false = nobody is reminded
    private Instant createdAt;

    protected Policy() {              // required by JPA
    }

    public Policy(int version, Duration inactivityWindow, List<Duration> reminderOffsets,
                  boolean remindersEnabled, Instant createdAt) {
        this.version = version;
        this.inactivityWindow = inactivityWindow.toString();
        this.reminderOffsets = reminderOffsets.stream().map(Duration::toString).collect(Collectors.joining(","));
        this.remindersEnabled = remindersEnabled;
        this.createdAt = createdAt;
    }

    public int getVersion() {
        return version;
    }

    public Duration getInactivityWindow() {
        return Duration.parse(inactivityWindow);
    }

    public List<Duration> getReminderOffsets() {
        return Arrays.stream(reminderOffsets.split(",")).map(Duration::parse).toList();
    }

    public boolean isRemindersEnabled() {
        return remindersEnabled;
    }
}
