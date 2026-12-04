package com.demo.cartactivity.repository;

import com.demo.cartactivity.entity.AbandonmentTimer;
import com.demo.cartactivity.entity.TimerId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface AbandonmentTimerRepository extends JpaRepository<AbandonmentTimer, TimerId> {

    /** Oldest due timers first, read via the primary-key index. SKIP LOCKED: two detectors never take the same row. */
    @Query(value = """
            SELECT * FROM abandonment_timer
             WHERE due_at <= :cutoff
             ORDER BY due_at
             LIMIT :limit
             FOR UPDATE SKIP LOCKED""", nativeQuery = true)
    List<AbandonmentTimer> claimDue(Instant cutoff, int limit);
}
