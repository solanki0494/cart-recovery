package com.demo.cartactivity.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Test-only clock: real time + an offset in seconds read from a shared file.
 * The pipeline verifier writes the file, so time jumps forward in every service at once.
 * Used only when app.fake-clock-file is set; otherwise the service uses the system clock.
 */
public class FakeClock extends Clock {

    private final Path offsetFile;

    public FakeClock(Path offsetFile) {
        this.offsetFile = offsetFile;
    }

    @Override
    public Instant instant() {
        return Instant.now().plusSeconds(offsetSeconds());
    }

    private long offsetSeconds() {
        try {
            return Long.parseLong(Files.readString(offsetFile).trim());
        } catch (IOException | NumberFormatException e) {
            return 0;                       // no file yet = real time
        }
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
