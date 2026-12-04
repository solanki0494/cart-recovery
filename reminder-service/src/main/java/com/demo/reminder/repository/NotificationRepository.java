package com.demo.reminder.repository;

import com.demo.reminder.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    boolean existsByCartIdAndStageAndStatus(String cartId, int stage, String status);

    /** Last reminder sent to this user, any cart (cool-down). */
    Optional<Notification> findTopByUserIdAndStatusOrderByCreatedAtDesc(String userId, String status);

    /** Reminders sent to this user since a time (daily cap). */
    long countByUserIdAndStatusAndCreatedAtAfter(String userId, String status, Instant since);

    /**
     * Lock this user until the transaction ends (Postgres advisory lock, no table needed).
     * Two jobs for two carts of the same user then check cool-down and cap one after the other, on any thread or instance.
     */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext(:userId))) locked", nativeQuery = true)
    int lockUser(String userId);
}
