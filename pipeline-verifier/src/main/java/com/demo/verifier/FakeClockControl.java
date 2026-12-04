package com.demo.verifier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;

/** Moves the services' clocks: writes "seconds to add to real time" into the shared file. */
@Component
public class FakeClockControl {

    private final Path offsetFile;
    private long offsetSeconds;

    public FakeClockControl(@Value("${app.fake-clock-file}") String offsetFile) {
        this.offsetFile = Path.of(offsetFile);
        this.offsetSeconds = readOffset();       // continue from an earlier run: time never goes back
    }

    private long readOffset() {
        try {
            return Long.parseLong(Files.readString(offsetFile).trim());
        } catch (IOException | NumberFormatException e) {
            return 0;
        }
    }

    public Instant now() {
        return Instant.now().plusSeconds(offsetSeconds);
    }

    /** Jump forward so that the services' "now" becomes the given time. */
    public void jumpTo(Instant target) {
        long newOffset = Duration.between(Instant.now(), target).getSeconds();
        if (newOffset < offsetSeconds) {
            throw new IllegalArgumentException("time only moves forward");
        }
        write(newOffset);
    }

    /** Write to a temp file, then rename: a service never reads a half-written number. */
    private void write(long seconds) {
        try {
            Files.createDirectories(offsetFile.toAbsolutePath().getParent());
            Path tmp = offsetFile.resolveSibling(offsetFile.getFileName() + ".tmp");
            Files.writeString(tmp, Long.toString(seconds));
            Files.move(tmp, offsetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            offsetSeconds = seconds;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
