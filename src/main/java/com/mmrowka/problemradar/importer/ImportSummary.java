package com.mmrowka.problemradar.importer;

import java.time.Duration;
import java.util.List;

public record ImportSummary(List<TableStats> tables, Duration duration) {

    public TableStats table(String name) {
        return tables.stream()
                .filter(stats -> stats.table().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No stats for table " + name));
    }

    public String format() {
        StringBuilder text = new StringBuilder("Reddit import finished in %d.%03d s%n"
                .formatted(duration.toSeconds(), duration.toMillisPart()));
        text.append("%-14s %10s %10s %10s %15s %13s%n"
                .formatted("table", "in source", "saved", "skipped", "removed bodies", "cleared refs"));
        for (TableStats stats : tables) {
            text.append("%-14s %10d %10d %10d %15d %13d%n".formatted(stats.table(), stats.read(), stats.saved(),
                    stats.skipped(), stats.removedBodies(), stats.clearedReferences()));
        }
        return text.toString();
    }
}
