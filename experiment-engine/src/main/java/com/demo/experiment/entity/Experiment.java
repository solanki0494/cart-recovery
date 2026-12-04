package com.demo.experiment.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "experiment")
public class Experiment {

    @Id
    private String experimentId;

    @Enumerated(EnumType.STRING)
    private ExperimentStatus status;

    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "experiment_id")
    @OrderBy("id")
    private List<Variant> variants;

    protected Experiment() {          // required by JPA
    }

    /**
     * Puts a user into a bucket 0..99 and returns the variant that owns that bucket.
     * Example with holdout 5 / reminded 95: buckets 0-4 -> holdout, 5-99 -> reminded.
     * The same user always gets the same bucket, and users spread evenly over the buckets.
     */
    public Variant pickVariant(String userId) {
        int bucket = bucketOf(experimentId + ":" + userId);
        int total = 0;
        for (Variant variant : variants) {
            total += variant.getWeight();
            if (bucket < total) {
                return variant;
            }
        }
        throw new IllegalStateException("variant weights of " + experimentId + " must add up to 100");
    }

    /** MD5-based hash (via a name-based UUID): stable across restarts and JVMs, evenly spread. */
    private static int bucketOf(String key) {
        long hash = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        return (int) Math.floorMod(hash, 100L);
    }

    public void stop() {
        this.status = ExperimentStatus.STOPPED;
    }

    public String getExperimentId() { return experimentId; }
    public ExperimentStatus getStatus() { return status; }
}
