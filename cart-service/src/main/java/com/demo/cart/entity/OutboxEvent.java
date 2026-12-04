package com.demo.cart.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One row per event. Debezium picks up each new row and publishes it to Kafka. */
@Entity
@Table(name = "outbox")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String aggregateType;   // "cart"  -> Kafka topic "cart-events"
    private String aggregateId;     // cartId  -> Kafka message key
    private String eventType;       // e.g. ITEM_ADDED
    private String payload;         // JSON   -> Kafka message value
    private Instant createdAt;

    protected OutboxEvent() {       // required by JPA
    }

    public OutboxEvent(String aggregateType, String aggregateId, String eventType, String payload, Instant createdAt) {
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.createdAt = createdAt;
    }
}
