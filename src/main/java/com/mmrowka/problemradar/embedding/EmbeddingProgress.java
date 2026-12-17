package com.mmrowka.problemradar.embedding;

import java.time.Duration;
import java.util.Locale;

/**
 * Progress lines for a long embedding run: done of total, chunks per second and time left.
 * The rate is the average since the start, so it does not jump with one slow batch.
 * Times are System.nanoTime() values, given by the caller so this can be tested without waiting.
 */
final class EmbeddingProgress {

    private final long total;
    private final long startNanos;

    EmbeddingProgress(long total, long startNanos) {
        this.total = total;
        this.startNanos = startNanos;
    }

    long total() {
        return total;
    }

    /** e.g. "Embedded 3200/50000 chunks (6.4%), 3.6 chunks/s, about 3h 36m 40s left" */
    String describe(long done, long nowNanos) {
        double rate = rate(done, nowNanos);
        String left = rate > 0
                ? "about " + format(Duration.ofSeconds(Math.round(Math.max(0, total - done) / rate))) + " left"
                : "time left unknown";
        return String.format(Locale.ROOT, "Embedded %d/%d chunks (%.1f%%), %.1f chunks/s, %s",
                done, total, percent(done), rate, left);
    }

    /** e.g. "Embedded 50000 of 50000 chunks in 3h 58m 12s, 3.5 chunks/s, 0 left without a vector" */
    String summary(long done, long saved, long nowNanos) {
        return String.format(Locale.ROOT,
                "Embedded %d of %d chunks in %s, %.1f chunks/s, %d left without a vector (content changed during the run)",
                saved, done, format(Duration.ofNanos(nowNanos - startNanos)), rate(done, nowNanos), done - saved);
    }

    private double rate(long done, long nowNanos) {
        double seconds = (nowNanos - startNanos) / 1e9;
        return seconds > 0 ? done / seconds : 0;
    }

    /** Never over 100%: chunks added during the run are read too, but were not in the total. */
    private double percent(long done) {
        return total == 0 ? 100 : Math.min(100, 100.0 * done / total);
    }

    static String format(Duration duration) {
        long seconds = duration.toSeconds();
        if (seconds >= 3600) {
            return String.format(Locale.ROOT, "%dh %02dm %02ds", seconds / 3600, seconds % 3600 / 60, seconds % 60);
        }
        if (seconds >= 60) {
            return String.format(Locale.ROOT, "%dm %02ds", seconds / 60, seconds % 60);
        }
        return seconds + "s";
    }
}
