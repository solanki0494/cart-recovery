package com.demo.verifier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Fake-clock verifier for the whole pipeline (cart-service -> detector -> reminder journeys -> dispatcher),
 * with the brief's default policy: abandoned after 30 min idle, reminders at 30 min, 1 h, 24 h after last activity.
 *
 * Six carts, one per behaviour. The clock jumps from step to step; after each jump the verifier checks that
 * exactly the expected CartAbandoned events and reminders have fired so far (nothing missing, nothing extra).
 */
@Component
public class AbandonmentScenario implements CommandLineRunner, ExitCodeGenerator {

    /** At time T0 + at: do the action, then these NEW outputs are expected (on top of all earlier ones). */
    private record Step(Duration at, String what, Runnable action, List<String> newAbandoned, List<String> newSent) {
    }

    private static final Duration WAIT_FOR_PIPELINE = Duration.ofSeconds(60);

    private final FakeClockControl clock;
    private final CartApi api;
    private final TopicRecorder recorder;
    private final String experimentId;
    private int failures;

    public AbandonmentScenario(FakeClockControl clock, CartApi api, TopicRecorder recorder,
                               @Value("${app.experiment-id}") String experimentId) {
        this.clock = clock;
        this.api = api;
        this.recorder = recorder;
        this.experimentId = experimentId;
    }

    @Override
    public void run(String... args) throws InterruptedException {
        String run = "run" + Long.toString(System.currentTimeMillis(), 36) + "-";   // unique ids per run
        String heartbeat = run + "hb";
        recorder.start(run);

        // Policy under test + warm-up: services refresh their cached policy, and normal traffic is flowing.
        api.useDefaultPolicy();
        api.addItem(heartbeat, "USER", run + "u-hb");
        clock.jumpTo(clock.now().plus(Duration.ofMinutes(2)));
        api.editItem(heartbeat);
        Thread.sleep(10_000);

        Instant t0 = clock.now();
        api.addItem(run + "P1", "USER", run + "u1");                     // idles: gets all 3 reminders
        api.addItem(run + "P2", "USER", run + "u2");                     // buys at +36m
        api.addItem(run + "P3", "USER", run + "u3");                     // edits at +10m: clock resets
        api.addItem(run + "P4", "USER", holdoutUser(run));               // holdout group: never reminded
        api.addItem(run + "P5", "GUEST", run + "session5");              // guest: detected, never reminded
        api.addItem(run + "P6", "USER", run + "u6");                     // comes back at +46m, then idles again

        List<Step> steps = List.of(
                step(10, "P3 edited (its 30 min restart)", () -> api.editItem(run + "P3"), List.of(), List.of()),
                step(31, "30 min idle: P1 P2 P4 P5 P6 abandoned; reminder 1 only for reminded users", null,
                        List.of("P1 v0", "P2 v0", "P4 v0", "P5 v0", "P6 v0"),
                        List.of("P1 reminder 1", "P2 reminder 1", "P6 reminder 1")),
                step(36, "P2 bought", () -> api.checkout(run + "P2"), List.of(), List.of()),
                step(41, "P3 idle 30 min since its edit", null, List.of("P3 v1"), List.of("P3 reminder 1")),
                step(46, "P6 shopper comes back (edit)", () -> api.editItem(run + "P6"), List.of(), List.of()),
                step(61, "1 h: P1 reminder 2; P2 (bought) and P6 (resumed) suppressed", null,
                        List.of(), List.of("P1 reminder 2")),
                step(71, "P3 reminder 2 (1 h after its edit)", null, List.of(), List.of("P3 reminder 2")),
                step(77, "P6 abandoned again (new idle period)", null, List.of("P6 v1"), List.of()),
                step(107, "P6 continues at reminder 2, not 1", null, List.of(), List.of("P6 reminder 2")),
                step(24 * 60 + 1, "24 h: P1 reminder 3; P2 gets nothing", null, List.of(), List.of("P1 reminder 3")),
                step(24 * 60 + 11, "P3 reminder 3", null, List.of(), List.of("P3 reminder 3")),
                step(24 * 60 + 47, "P6 reminder 3", null, List.of(), List.of("P6 reminder 3")));

        List<String> expectedAbandoned = new ArrayList<>();
        List<String> expectedSent = new ArrayList<>();
        System.out.printf("%nFake-clock verifier (run %s) — T0 = %s%n%n", run, t0);
        for (Step step : steps) {
            clock.jumpTo(t0.plus(step.at()));
            if (step.action() != null) {
                step.action().run();
            }
            expectedAbandoned.addAll(step.newAbandoned());
            expectedSent.addAll(step.newSent());
            Collections.sort(expectedAbandoned);      // the recorder returns sorted lists
            Collections.sort(expectedSent);
            check(step, heartbeat, expectedAbandoned, expectedSent);
        }
        System.out.printf("%n%s: %d of %d steps passed. Restart the services before using them with real time again.%n",
                failures == 0 ? "PASS" : "FAIL", steps.size() - failures, steps.size());
        recorder.close();
    }

    /** Waits until the outputs match (or 60 s), keeps site traffic flowing meanwhile, then reports. */
    private void check(Step step, String heartbeat, List<String> expectedAbandoned, List<String> expectedSent) {
        long deadline = System.nanoTime() + WAIT_FOR_PIPELINE.toNanos();
        long settleUntil = Long.MAX_VALUE;
        while (System.nanoTime() < Math.min(deadline, settleUntil)) {
            api.editItem(heartbeat);            // other shoppers keep the pipeline busy (silence != inactivity)
            for (int i = 0; i < 3; i++) {
                recorder.poll();
            }
            boolean matches = recorder.abandoned().equals(expectedAbandoned) && recorder.sent().equals(expectedSent);
            if (matches && settleUntil == Long.MAX_VALUE) {
                settleUntil = System.nanoTime() + Duration.ofSeconds(6).toNanos();   // make sure nothing EXTRA follows
            } else if (!matches) {
                settleUntil = Long.MAX_VALUE;
            }
        }
        boolean pass = recorder.abandoned().equals(expectedAbandoned) && recorder.sent().equals(expectedSent);
        System.out.printf("  %-6s T0+%-7s %-75s%s%n", pass ? "PASS" : "FAIL", format(step.at()), step.what(),
                pass ? describe(step) : "");
        if (!pass) {
            failures++;
            report("abandoned", expectedAbandoned, recorder.abandoned());
            report("reminders", expectedSent, recorder.sent());
        }
    }

    private static String describe(Step step) {
        List<String> news = new ArrayList<>(step.newAbandoned().stream().map(a -> "abandoned " + a).toList());
        news.addAll(step.newSent().stream().map(s -> "sent " + s).toList());
        return news.isEmpty() ? "(nothing new fired)" : String.join(", ", news);
    }

    private static void report(String what, List<String> expected, List<String> actual) {
        List<String> missing = new ArrayList<>(expected);
        actual.forEach(missing::remove);                  // removes one copy each, so duplicates are left over
        List<String> extra = new ArrayList<>(actual);
        expected.forEach(extra::remove);
        if (!missing.isEmpty() || !extra.isEmpty()) {
            System.out.printf("           %s missing: %s   unexpected: %s%n", what, missing, extra);
        }
    }

    /** A user id that the experiment engine puts in the 5% holdout (same hash as experiment-engine). */
    private String holdoutUser(String run) {
        for (int i = 0; ; i++) {
            String userId = run + "h" + i;
            long hash = UUID.nameUUIDFromBytes((experimentId + ":" + userId).getBytes(StandardCharsets.UTF_8))
                    .getMostSignificantBits();
            if (Math.floorMod(hash, 100L) < 5) {
                return userId;
            }
        }
    }

    private static Step step(int minutes, String what, Runnable action, List<String> newAbandoned, List<String> newSent) {
        return new Step(Duration.ofMinutes(minutes), what, action, newAbandoned, newSent);
    }

    private static String format(Duration d) {
        return d.toHours() >= 24 ? "%dh%02dm".formatted(d.toHours(), d.toMinutesPart()) : "%dm".formatted(d.toMinutes());
    }

    @Override
    public int getExitCode() {
        return failures == 0 ? 0 : 1;
    }
}
