package com.demo.cartactivity.detector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Poller: every few seconds, handle all due timers in batches of 500. Safe to run on many instances (SKIP LOCKED). */
@Component
public class AbandonmentDetector {

    private static final Logger log = LoggerFactory.getLogger(AbandonmentDetector.class);

    private final AbandonmentService abandonmentService;
    private final IngestMonitor ingestMonitor;

    public AbandonmentDetector(AbandonmentService abandonmentService, IngestMonitor ingestMonitor) {
        this.abandonmentService = abandonmentService;
        this.ingestMonitor = ingestMonitor;
    }

    @Scheduled(fixedDelayString = "${app.detector.interval}")
    public void run() {
        if (ingestMonitor.isStalled()) {
            log.warn("no cart events received recently: detection paused (silence is not inactivity)");
            return;
        }
        int handled;
        do {
            handled = abandonmentService.processDueTimers(ingestMonitor.cutoff());
        } while (handled == AbandonmentService.BATCH_SIZE);   // a full batch means there may be more due
    }
}
