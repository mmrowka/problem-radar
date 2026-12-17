package com.mmrowka.problemradar.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;

class EmbeddingProgressTests {

    /** Any start: only the difference to it matters. */
    private static final long START = 5_000_000_000L;

    @Test
    void describesDoneRateAndTimeLeft() {
        EmbeddingProgress progress = new EmbeddingProgress(1000, START);

        assertThat(progress.describe(250, at(100)))
                .isEqualTo("Embedded 250/1000 chunks (25.0%), 2.5 chunks/s, about 5m 00s left");
    }

    @Test
    void givesHoursForALongRun() {
        EmbeddingProgress progress = new EmbeddingProgress(50_000, START);

        assertThat(progress.describe(10_000, at(3600)))
                .isEqualTo("Embedded 10000/50000 chunks (20.0%), 2.8 chunks/s, about 4h 00m 00s left");
    }

    @Test
    void doesNotGuessTheTimeLeftBeforeAnythingIsDone() {
        EmbeddingProgress progress = new EmbeddingProgress(1000, START);

        assertThat(progress.describe(0, at(30))).endsWith("0.0 chunks/s, time left unknown");
        assertThat(progress.describe(0, START)).endsWith("time left unknown");
    }

    @Test
    void staysAt100PercentWhenChunksWereAddedDuringTheRun() {
        EmbeddingProgress progress = new EmbeddingProgress(10, START);

        assertThat(progress.describe(12, at(10)))
                .isEqualTo("Embedded 12/10 chunks (100.0%), 1.2 chunks/s, about 0s left");
    }

    @Test
    void nothingToDoIsDone() {
        assertThat(new EmbeddingProgress(0, START).describe(0, at(1))).contains("(100.0%)");
    }

    @Test
    void summarizesTheRun() {
        EmbeddingProgress progress = new EmbeddingProgress(14_644, START);

        assertThat(progress.summary(14_644, 14_642, at(7322))).isEqualTo(
                "Embedded 14642 of 14644 chunks in 2h 02m 02s, 2.0 chunks/s,"
                        + " 2 left without a vector (content changed during the run)");
    }

    @ParameterizedTest
    @CsvSource({"0, 0s", "59, 59s", "60, 1m 00s", "3599, 59m 59s", "3600, 1h 00m 00s", "90061, 25h 01m 01s"})
    void formatsDurations(long seconds, String expected) {
        assertThat(EmbeddingProgress.format(Duration.ofSeconds(seconds))).isEqualTo(expected);
    }

    private static long at(long secondsAfterStart) {
        return START + Duration.ofSeconds(secondsAfterStart).toNanos();
    }
}
