package com.mmrowka.problemradar.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.time.Duration;

class EmbeddingSummaryTests {

    @Test
    void formatsSizesInPowersOf1024() {
        assertThat(EmbeddingSummary.size(0)).isEqualTo("0 B");
        assertThat(EmbeddingSummary.size(1023)).isEqualTo("1023 B");
        assertThat(EmbeddingSummary.size(8192)).isEqualTo("8.0 kB");
        assertThat(EmbeddingSummary.size(1536L * 1024 * 1024)).isEqualTo("1.5 GB");
    }

    @Test
    void formatsTheSummary() {
        EmbeddingSummary summary = new EmbeddingSummary(4000, Duration.ofSeconds(3725),
                new ChunksTableState(50_000, 12, 200L * 1024 * 1024, 5L * 1024 * 1024));

        assertThat(summary.format()).isEqualTo("""
                Embedding finished in 1h 02m 05s
                embedded now:        4000
                with embedding:      50000
                without embedding:   12
                chunks table size:   205.0 MB (data 200.0 MB, indexes 5.0 MB)
                """);
    }
}
