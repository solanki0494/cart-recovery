package com.demo.cart.repository;

import com.demo.cart.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /** One DELETE statement for all old rows (a derived deleteBy... method would load and delete them one by one). */
    @Modifying
    @Query("delete from OutboxEvent e where e.createdAt < :cutoff")
    int deleteCreatedBefore(Instant cutoff);
}
