package com.mmrowka.problemradar.chunking;

import com.mmrowka.problemradar.embedding.Chunk;
import com.mmrowka.problemradar.embedding.ChunkType;
import com.mmrowka.problemradar.embedding.Parser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits non-duplicate posts and their comments into chunks and keeps the chunks table in step with them.
 * A chunk whose content did not change keeps its row and embedding. Each batch of posts is one transaction.
 */
@Component
@Profile("chunk")
@RequiredArgsConstructor
@Slf4j
public class ChunkingJob {

    static final int BATCH_SIZE = 500;

    private final JdbcClient jdbcClient;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Parser parser = new Parser();

    public ChunkingSummary run() {
        Instant start = Instant.now();
        Counter counter = new Counter();

        counter.duplicatesSkipped = jdbcClient.sql("SELECT count(*) FROM posts WHERE duplicate_of IS NOT NULL")
                .query(Long.class).single();
        // a post that became a duplicate after a new import must not keep its old chunks
        counter.deleted += transactionTemplate.execute(status -> jdbcClient.sql("""
                DELETE FROM chunks c USING posts p
                WHERE p.id = c.post_id AND p.duplicate_of IS NOT NULL""").update());

        String lastId = "";
        while (true) {
            List<Post> posts = nextPosts(lastId);
            if (posts.isEmpty()) {
                break;
            }
            transactionTemplate.executeWithoutResult(status -> saveBatch(posts, counter));
            lastId = posts.getLast().id();
            log.info("Chunked {} posts", counter.postsProcessed);
        }

        return new ChunkingSummary(counter.postsProcessed, counter.duplicatesSkipped, counter.postChunks,
                counter.commentChunks, counter.inserted, counter.changed, counter.unchanged, counter.deleted,
                counter.longestChunkWords, Duration.between(start, Instant.now()));
    }

    private List<Post> nextPosts(String lastId) {
        return jdbcClient.sql("""
                        SELECT id, title, body FROM posts
                        WHERE duplicate_of IS NULL AND id > :lastId
                        ORDER BY id
                        LIMIT :limit""")
                .param("lastId", lastId)
                .param("limit", BATCH_SIZE)
                .query((row, n) -> new Post(row.getString("id"), row.getString("title"), row.getString("body")))
                .list();
    }

    private void saveBatch(List<Post> posts, Counter counter) {
        List<String> postIds = posts.stream().map(Post::id).toList();
        Map<String, List<String>> comments = comments(postIds);
        Map<ChunkKey, String> existing = existingChunks(postIds);

        List<Object[]> inserts = new ArrayList<>();
        List<Object[]> updates = new ArrayList<>();
        for (Post post : posts) {
            for (Chunk chunk : parser.parse(post.title(), post.body(), comments.getOrDefault(post.id(), List.of()))) {
                count(chunk, counter);
                ChunkKey key = new ChunkKey(post.id(), chunk.chunkType().name(), chunk.orderNumber());
                String oldContent = existing.remove(key);
                if (oldContent == null) {
                    inserts.add(new Object[]{chunk.id(), key.postId(), key.chunkType(), key.orderNumber(),
                            chunk.chunk()});
                } else if (!oldContent.equals(chunk.chunk())) {
                    updates.add(new Object[]{chunk.chunk(), key.postId(), key.chunkType(), key.orderNumber()});
                } else {
                    counter.unchanged++;
                }
            }
            counter.postsProcessed++;
        }
        // what is left in existing is no longer produced by the parser
        List<Object[]> deletes = existing.keySet().stream()
                .map(key -> new Object[]{key.postId(), key.chunkType(), key.orderNumber()})
                .toList();

        jdbcTemplate.batchUpdate("""
                INSERT INTO chunks (id, post_id, chunk_type, order_number, content)
                VALUES (?, ?, ?, ?, ?)""", inserts);
        jdbcTemplate.batchUpdate("""
                UPDATE chunks SET content = ?, embedding = NULL
                WHERE post_id = ? AND chunk_type = ? AND order_number = ?""", updates);
        jdbcTemplate.batchUpdate("""
                DELETE FROM chunks WHERE post_id = ? AND chunk_type = ? AND order_number = ?""", deletes);
        counter.inserted += inserts.size();
        counter.changed += updates.size();
        counter.deleted += deletes.size();
    }

    private Map<String, List<String>> comments(List<String> postIds) {
        Map<String, List<String>> comments = new HashMap<>();
        jdbcClient.sql("""
                        SELECT post_id, body FROM comments
                        WHERE post_id IN (:postIds) AND body IS NOT NULL
                        ORDER BY post_id, created_at, id""")
                .param("postIds", postIds)
                .query(row -> {
                    comments.computeIfAbsent(row.getString("post_id"), id -> new ArrayList<>())
                            .add(row.getString("body"));
                });
        return comments;
    }

    private Map<ChunkKey, String> existingChunks(List<String> postIds) {
        Map<ChunkKey, String> existing = new LinkedHashMap<>();
        jdbcClient.sql("""
                        SELECT post_id, chunk_type, order_number, content FROM chunks
                        WHERE post_id IN (:postIds)""")
                .param("postIds", postIds)
                .query(row -> {
                    existing.put(new ChunkKey(row.getString("post_id"), row.getString("chunk_type"),
                            row.getInt("order_number")), row.getString("content"));
                });
        return existing;
    }

    private static void count(Chunk chunk, Counter counter) {
        if (chunk.chunkType() == ChunkType.POST) {
            counter.postChunks++;
        } else {
            counter.commentChunks++;
        }
        counter.longestChunkWords = Math.max(counter.longestChunkWords, chunk.chunk().split("\\s+").length);
    }

    private record Post(String id, String title, String body) {
    }

    private record ChunkKey(String postId, String chunkType, int orderNumber) {
    }

    private static class Counter {
        private long postsProcessed;
        private long duplicatesSkipped;
        private long postChunks;
        private long commentChunks;
        private long inserted;
        private long changed;
        private long unchanged;
        private long deleted;
        private int longestChunkWords;
    }
}
