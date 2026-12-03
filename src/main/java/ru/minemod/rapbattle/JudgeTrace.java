package ru.minemod.rapbattle;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Match IDs link client transcription, server requests and the result in latest.log. */
public final class JudgeTrace {
    private static final Logger LOG = LoggerFactory.getLogger("rapbattle.judge");
    private final String label;
    private final long start = System.nanoTime();

    public JudgeTrace(UUID id, String stage) {
        label = id + " " + stage;
    }

    long millis() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    public void info(String message) {
        LOG.info("[RapBattle/Judge] {} +{} мс | {}", label, millis(), message);
    }

    void warn(String message) {
        LOG.warn("[RapBattle/Judge] {} +{} мс | {}", label, millis(), message);
    }
}
