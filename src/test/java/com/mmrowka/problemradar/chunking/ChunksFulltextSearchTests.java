package com.mmrowka.problemradar.chunking;

import static org.assertj.core.api.Assertions.assertThat;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

/** The generated tsvector column and GIN index from V4, on made-up chunks in a Testcontainers database. */
@SpringBootTest(properties = {
        "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Import(TestcontainersConfiguration.class)
class ChunksFulltextSearchTests {

    private static final UUID WEBHOOK = id(1);
    private static final UUID INVOICE = id(2);
    private static final UUID LOGIN = id(3);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetData() {
        jdbcTemplate.execute("TRUNCATE posts CASCADE");
        jdbcTemplate.update("""
                INSERT INTO posts (id, subreddit, title, created_at) VALUES ('p1', 'madeup', 'Invented', now())""");
        insertChunk(WEBHOOK, 0, "Our webhook keeps firing twice for every payment");
        insertChunk(INVOICE, 1, "Sending invoices by hand takes the whole afternoon");
        insertChunk(LOGIN, 2, "The login page is slow and the reset email never arrives");
    }

    @Test
    void addsTheSearchColumnAndItsIndex() {
        String column = jdbcTemplate.queryForObject("""
                SELECT data_type || ' ' || is_generated FROM information_schema.columns
                WHERE table_name = 'chunks' AND column_name = 'search'""", String.class);
        String index = jdbcTemplate.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE tablename = 'chunks' AND indexname = 'chunks_search_idx'",
                String.class);

        assertThat(column).isEqualTo("tsvector ALWAYS");
        assertThat(index).contains("USING gin (search)");
    }

    @Test
    void findsAWordByItsStem() {
        assertThat(matching("webhooks")).containsExactly(WEBHOOK);
        assertThat(matching("invoice")).containsExactly(INVOICE);
    }

    @Test
    void queryOfStopWordsOnlyFindsNothing() {
        assertThat(matching("the and")).isEmpty();
    }

    @Test
    void searchFollowsAContentUpdate() {
        jdbcTemplate.update("UPDATE chunks SET content = 'Exporting reports to spreadsheets is broken' WHERE id = ?",
                WEBHOOK);

        assertThat(matching("webhook")).isEmpty();
        assertThat(matching("spreadsheet")).containsExactly(WEBHOOK);
    }

    private List<UUID> matching(String query) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM chunks WHERE search @@ websearch_to_tsquery('english', ?) ORDER BY id",
                UUID.class, query);
    }

    private void insertChunk(UUID id, int order, String content) {
        jdbcTemplate.update("""
                INSERT INTO chunks (id, post_id, chunk_type, order_number, content) VALUES (?, 'p1', 'POST', ?, ?)""",
                id, order, content);
    }

    private static UUID id(int n) {
        return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(n));
    }
}
