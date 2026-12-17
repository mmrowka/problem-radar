package com.mmrowka.problemradar.chunking;

import static org.assertj.core.api.Assertions.assertThat;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Chunks made-up posts in a Testcontainers database. The parser uses 350 words with a 50-word overlap. */
@SpringBootTest(properties = "spring.ai.ollama.base-url=http://localhost:1")
@ActiveProfiles("chunk")
@Import(TestcontainersConfiguration.class)
class ChunkingJobTests {

    /** 800 words give three POST chunks: words 1-350, 301-650 and 601-800. */
    private static final String LONG_BODY = words(1, 800);

    @Autowired
    private ChunkingJob chunkingJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetData() {
        jdbcTemplate.execute("TRUNCATE posts CASCADE");
        insertPost("p1", "Invented title", "Short invented body", null);
        insertPost("p2", "Long post", LONG_BODY, null);
        insertPost("p3", "Invented title", "Short invented body", "p1");
        insertComment("c2", "p1", "second", 200);
        insertComment("c1", "p1", "first", 100);
        insertComment("c0", "p1", null, 50);
        insertComment("c9", "p3", "comment on a duplicate", 100);
    }

    @Test
    void savesChunksAndSkipsDuplicates() {
        ChunkingSummary summary = chunkingJob.run();

        assertThat(summary.postsProcessed()).isEqualTo(2);
        assertThat(summary.duplicatesSkipped()).isEqualTo(1);
        assertThat(summary.postChunks()).isEqualTo(4);
        assertThat(summary.commentChunks()).isEqualTo(1);
        assertThat(summary.inserted()).isEqualTo(5);
        assertThat(summary.changed()).isZero();
        assertThat(summary.unchanged()).isZero();
        assertThat(summary.deleted()).isZero();
        assertThat(summary.longestChunkWords()).isEqualTo(352);

        assertThat(chunkKeys()).containsExactly(
                "p1 COMMENTS 0", "p1 POST 0", "p2 POST 0", "p2 POST 1", "p2 POST 2");
        assertThat(content("p1", "COMMENTS", 0)).isEqualTo("Invented title first second");
        assertThat(content("p1", "POST", 0)).isEqualTo("Invented title Short invented body");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM chunks WHERE embedding IS NOT NULL",
                Long.class)).isZero();
    }

    @Test
    void secondRunWithoutChangesKeepsRowsAndEmbeddings() {
        chunkingJob.run();
        setEmbeddings();
        List<String> before = rows();

        ChunkingSummary summary = chunkingJob.run();

        assertThat(summary.unchanged()).isEqualTo(5);
        assertThat(summary.inserted() + summary.changed() + summary.deleted()).isZero();
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void changedContentClearsOnlyThatChunksEmbedding() {
        chunkingJob.run();
        setEmbeddings();
        String idBefore = id("p2", "POST", 2);
        // word 700 is only in the third chunk (words 601-800)
        jdbcTemplate.update("UPDATE posts SET body = replace(body, ' w700 ', ' changed ') WHERE id = 'p2'");

        ChunkingSummary summary = chunkingJob.run();

        assertThat(summary.changed()).isEqualTo(1);
        assertThat(summary.unchanged()).isEqualTo(4);
        assertThat(summary.inserted() + summary.deleted()).isZero();
        assertThat(chunksWithoutEmbedding()).containsExactly("p2 POST 2");
        assertThat(content("p2", "POST", 2)).contains(" changed ");
        assertThat(id("p2", "POST", 2)).isEqualTo(idBefore);
    }

    @Test
    void shortenedPostLosesExtraChunks() {
        chunkingJob.run();
        setEmbeddings();
        jdbcTemplate.update("UPDATE posts SET body = ? WHERE id = 'p2'", words(1, 100));

        ChunkingSummary summary = chunkingJob.run();

        assertThat(summary.changed()).isEqualTo(1);
        assertThat(summary.deleted()).isEqualTo(2);
        assertThat(summary.unchanged()).isEqualTo(2);
        assertThat(chunkKeys()).containsExactly("p1 COMMENTS 0", "p1 POST 0", "p2 POST 0");
        assertThat(chunksWithoutEmbedding()).containsExactly("p2 POST 0");
    }

    @Test
    void postThatBecameADuplicateLosesItsChunks() {
        chunkingJob.run();
        jdbcTemplate.update("UPDATE posts SET duplicate_of = 'p1' WHERE id = 'p2'");

        ChunkingSummary summary = chunkingJob.run();

        assertThat(summary.duplicatesSkipped()).isEqualTo(2);
        assertThat(summary.deleted()).isEqualTo(3);
        assertThat(chunkKeys()).containsExactly("p1 COMMENTS 0", "p1 POST 0");
    }

    @Test
    void processesPostsInSeveralBatches() {
        IntStream.range(0, ChunkingJob.BATCH_SIZE + 1)
                .forEach(n -> insertPost("bulk%04d".formatted(n), "Bulk " + n, "Body " + n, null));

        ChunkingSummary summary = chunkingJob.run();

        assertThat(summary.postsProcessed()).isEqualTo(ChunkingJob.BATCH_SIZE + 3);
        assertThat(jdbcTemplate.queryForObject("SELECT count(DISTINCT post_id) FROM chunks", Long.class))
                .isEqualTo(ChunkingJob.BATCH_SIZE + 3);
    }

    private static String words(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(n -> "w" + n).collect(Collectors.joining(" "));
    }

    private void insertPost(String id, String title, String body, String duplicateOf) {
        jdbcTemplate.update("""
                INSERT INTO posts (id, subreddit, title, body, created_at, duplicate_of)
                VALUES (?, 'madeup', ?, ?, now(), ?)""", id, title, body, duplicateOf);
    }

    private void insertComment(String id, String postId, String body, long createdAtSeconds) {
        jdbcTemplate.update("""
                INSERT INTO comments (id, post_id, body, created_at)
                VALUES (?, ?, ?, to_timestamp(?))""", id, postId, body, createdAtSeconds);
    }

    private void setEmbeddings() {
        jdbcTemplate.update("UPDATE chunks SET embedding = array_fill(0.5, ARRAY[768])::vector");
    }

    private List<String> chunkKeys() {
        return jdbcTemplate.queryForList("""
                SELECT post_id || ' ' || chunk_type || ' ' || order_number FROM chunks
                ORDER BY post_id, chunk_type, order_number""", String.class);
    }

    private List<String> chunksWithoutEmbedding() {
        return jdbcTemplate.queryForList("""
                SELECT post_id || ' ' || chunk_type || ' ' || order_number FROM chunks
                WHERE embedding IS NULL ORDER BY post_id, chunk_type, order_number""", String.class);
    }

    private List<String> rows() {
        return jdbcTemplate.queryForList("""
                SELECT concat_ws('|', id, post_id, chunk_type, order_number, content, embedding::text) FROM chunks
                ORDER BY post_id, chunk_type, order_number""", String.class);
    }

    private String content(String postId, String type, int order) {
        return jdbcTemplate.queryForObject("""
                SELECT content FROM chunks WHERE post_id = ? AND chunk_type = ? AND order_number = ?""",
                String.class, postId, type, order);
    }

    private String id(String postId, String type, int order) {
        return jdbcTemplate.queryForObject("""
                SELECT id::text FROM chunks WHERE post_id = ? AND chunk_type = ? AND order_number = ?""",
                String.class, postId, type, order);
    }
}
