package com.mmrowka.problemradar.chunking;

import java.time.Duration;

/**
 * Result of one chunking run.
 *
 * @param postsProcessed    posts split into chunks
 * @param duplicatesSkipped posts skipped because they duplicate another post
 * @param postChunks        POST chunks the posts give now
 * @param commentChunks     COMMENTS chunks the posts give now
 * @param inserted          chunks that were not in the table
 * @param changed           chunks whose content changed; their embedding was cleared
 * @param unchanged         chunks left as they were, embedding included
 * @param deleted           chunks removed: the post now gives fewer chunks, or it became a duplicate
 * @param longestChunkWords words in the longest chunk
 */
public record ChunkingSummary(long postsProcessed, long duplicatesSkipped, long postChunks, long commentChunks,
                              long inserted, long changed, long unchanged, long deleted, int longestChunkWords,
                              Duration duration) {

    public String format() {
        return """
                Chunking finished in %d.%03d s
                posts processed:     %d
                duplicates skipped:  %d
                chunks POST:         %d
                chunks COMMENTS:     %d
                new:                 %d
                changed:             %d
                unchanged:           %d
                deleted:             %d
                longest chunk:       %d words
                """.formatted(duration.toSeconds(), duration.toMillisPart(), postsProcessed, duplicatesSkipped,
                postChunks, commentChunks, inserted, changed, unchanged, deleted, longestChunkWords);
    }
}
