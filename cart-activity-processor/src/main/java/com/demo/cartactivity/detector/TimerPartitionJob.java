package com.demo.cartactivity.detector;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * abandonment_timer has one partition per day (UTC).
 * Creates yesterday .. today+8 ahead of time, and drops old days once they are empty
 * (dropping a partition is instant and leaves no bloat, unlike deleting millions of rows).
 */
@Component
public class TimerPartitionJob {

    private static final Logger log = LoggerFactory.getLogger(TimerPartitionJob.class);
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd");

    private static final int DAYS_AHEAD = 8;      // longest inactivity window (7 days, see PolicyService) + 1

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public TimerPartitionJob(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @PostConstruct                                                        // before the Kafka listener inserts timers
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    public void maintain() {
        LocalDate today = LocalDate.now(clock);
        for (int day = -1; day <= DAYS_AHEAD; day++) {
            create(today.plusDays(day));
        }
        for (int day = -7; day <= -2; day++) {
            dropIfEmpty(today.plusDays(day));
        }
    }

    private void create(LocalDate day) {
        jdbc.execute("CREATE TABLE IF NOT EXISTS %s PARTITION OF abandonment_timer FOR VALUES FROM ('%s 00:00+00') TO ('%s 00:00+00')"
                .formatted(name(day), day, day.plusDays(1)));
    }

    /** A day still holding timers (detector was down) is kept until they are handled. */
    private void dropIfEmpty(LocalDate day) {
        String table = name(day);
        Boolean exists = jdbc.queryForObject("SELECT to_regclass(?) IS NOT NULL", Boolean.class, table);
        if (Boolean.TRUE.equals(exists)
                && Boolean.TRUE.equals(jdbc.queryForObject("SELECT NOT EXISTS (SELECT 1 FROM " + table + ")", Boolean.class))) {
            jdbc.execute("DROP TABLE " + table);
            log.info("dropped empty timer partition {}", table);
        }
    }

    private static String name(LocalDate day) {
        return "abandonment_timer_" + NAME.format(day);
    }
}
