package com.demo.cartactivity.entity;

import jakarta.persistence.Embeddable;

import java.time.Instant;

/** Primary key of a timer. due_at first: the table is partitioned and indexed by it. */
@Embeddable
public record TimerId(Instant dueAt, String cartId) {
}
