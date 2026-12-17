package com.mmrowka.problemradar.embedding;

import com.mmrowka.problemradar.chunking.model.EmbeddingChunk;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Reads chunks that still need an embedding and saves their vectors. */
@Repository
@RequiredArgsConstructor
public class EmbeddingRepository {

    /** Length of every vector: chunks.embedding is vector(768) (V3 migration), the size nomic-embed-text gives. */
    public static final int DIMENSIONS = 768;

    /** Lower than any id from {@link UUID#randomUUID()}, so a batch read can start from it. */
    public static final UUID FIRST = new UUID(0, 0);

    private final JdbcClient jdbcClient;
    private final JdbcTemplate jdbcTemplate;

    /** How many chunks still need an embedding. */
    public long countWithoutEmbedding() {
        return jdbcClient.sql("SELECT count(*) FROM chunks WHERE embedding IS NULL").query(Long.class).single();
    }

    /** Chunks with and without a vector, and the table's size on disk. */
    public ChunksTableState tableState() {
        return jdbcClient.sql("""
                        SELECT count(embedding) AS with_embedding,
                               count(*) - count(embedding) AS without_embedding,
                               pg_table_size('chunks') AS data_bytes,
                               pg_indexes_size('chunks') AS index_bytes
                        FROM chunks""")
                .query((row, n) -> new ChunksTableState(row.getLong("with_embedding"),
                        row.getLong("without_embedding"), row.getLong("data_bytes"), row.getLong("index_bytes")))
                .single();
    }

    /**
     * The next batch of chunks without an embedding, ordered by id, with ids greater than {@code afterId}.
     * Pass {@link #FIRST} for the first batch, then the id of the last chunk of the previous batch.
     * Paging by id rather than OFFSET keeps every batch as fast as the first, and the read moves on
     * even when a chunk of an earlier batch was not saved.
     */
    public List<EmbeddingChunk> findWithoutEmbedding(UUID afterId, int limit) {
        return jdbcClient.sql("""
                        SELECT id, content FROM chunks
                        WHERE embedding IS NULL AND id > :afterId
                        ORDER BY id
                        LIMIT :limit""")
                .param("afterId", afterId)
                .param("limit", limit)
                .query((row, n) -> EmbeddingChunk.builder()
                        .id(row.getObject("id", UUID.class))
                        .content(row.getString("content"))
                        .build())
                .list();
    }

    /**
     * Saves one vector per chunk, in the same order as {@code chunks}. A chunk whose content changed
     * since it was read (the chunk job sets embedding back to NULL then) is left alone, so it is never
     * saved with the vector of its old text. One transaction: either the whole batch is saved or none of it.
     *
     * @return how many chunks got a vector
     */
    @Transactional
    public int saveEmbeddings(List<EmbeddingChunk> chunks, List<float[]> embeddings) {
        if (chunks.size() != embeddings.size()) {
            throw new IllegalArgumentException(
                    "Got %d embeddings for %d chunks".formatted(embeddings.size(), chunks.size()));
        }

        List<Object[]> rows = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            EmbeddingChunk chunk = chunks.get(i);
            rows.add(new Object[]{toVector(embeddings.get(i)), chunk.id(), chunk.content()});
        }

        int[] updated = jdbcTemplate.batchUpdate("""
                UPDATE chunks SET embedding = ?::vector
                WHERE id = ? AND content = ?""", rows);
        return Arrays.stream(updated).sum();
    }

    /** pgvector's text form: [0.1,0.2,...] */
    private static String toVector(float[] embedding) {
        StringBuilder text = new StringBuilder(embedding.length * 12).append('[');
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(embedding[i]);
        }
        return text.append(']').toString();
    }
}
