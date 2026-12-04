package com.demo.cartactivity.detector;

import com.demo.cartactivity.dto.CartEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;

/**
 * Silence is not inactivity. If events arrive late (spike) or stop (Kafka / Debezium down), every cart looks idle.
 *  - cutoff(): "now" minus how far behind the listener is. Late data delays detection instead of faking abandonment.
 *  - isStalled(): no event at all for max-silence -> the detector pauses.
 */
@Component
public class IngestMonitor {

    private final Clock clock;
    private final Duration maxSilence;
    private volatile Instant lastBatchAt;                 // null until the first batch after startup
    private volatile Duration lag = Duration.ZERO;

    public IngestMonitor(Clock clock, @Value("${app.detector.max-silence}") Duration maxSilence) {
        this.clock = clock;
        this.maxSilence = maxSilence;
    }

    /** Called by the listener after each saved batch. */
    public void batchProcessed(Collection<CartEvent> events) {
        Instant now = clock.instant();
        events.stream().map(CartEvent::occurredAt).min(Instant::compareTo).ifPresent(oldest -> {
            Duration behind = Duration.between(oldest, now);
            lag = behind.isNegative() ? Duration.ZERO : behind;
            lastBatchAt = now;
        });
    }

    public boolean isStalled() {
        return lastBatchAt == null || clock.instant().isAfter(lastBatchAt.plus(maxSilence));
    }

    public Instant cutoff() {
        return clock.instant().minus(lag);
    }
}
