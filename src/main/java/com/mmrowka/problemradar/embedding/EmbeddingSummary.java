package com.mmrowka.problemradar.embedding;

import java.time.Duration;
import java.util.Locale;

/**
 * Result of one embedding run, with the chunks table as it is at the end.
 *
 * @param embedded chunks that got a vector in this run
 */
public record EmbeddingSummary(long embedded, Duration duration, ChunksTableState table) {

    public String format() {
        return """
                Embedding finished in %s
                embedded now:        %d
                with embedding:      %d
                without embedding:   %d
                chunks table size:   %s (data %s, indexes %s)
                """.formatted(EmbeddingProgress.format(duration), embedded, table.withEmbedding(),
                table.withoutEmbedding(), size(table.totalBytes()), size(table.dataBytes()), size(table.indexBytes()));
    }

    /** e.g. "512 B", "8.0 kB", "1.4 GB", in powers of 1024 like PostgreSQL's pg_size_pretty. */
    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"kB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }
}
