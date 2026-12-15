package com.mmrowka.problemradar.importer;

/**
 * Row counts for one imported table.
 *
 * @param read              rows in the source
 * @param saved             rows inserted or updated in Postgres
 * @param skipped           rows not saved: no id, or they point at a missing post or problem
 * @param removedBodies     saved rows whose body was only a removal marker, e.g. "[removed]", and became NULL
 * @param clearedReferences saved rows whose duplicate/merge target does not exist, so the reference became NULL
 */
public record TableStats(String table, long read, long saved, long skipped, long removedBodies,
                         long clearedReferences) {
}
