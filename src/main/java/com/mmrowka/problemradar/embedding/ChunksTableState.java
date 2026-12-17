package com.mmrowka.problemradar.embedding;

/**
 * State of the chunks table after a run.
 *
 * @param withEmbedding    chunks that have a vector
 * @param withoutEmbedding chunks still without one
 * @param dataBytes        rows on disk, TOAST included (a 768-dimension vector takes about 3 KB)
 * @param indexBytes       all indexes of the table
 */
public record ChunksTableState(long withEmbedding, long withoutEmbedding, long dataBytes, long indexBytes) {

    public long totalBytes() {
        return dataBytes + indexBytes;
    }
}
