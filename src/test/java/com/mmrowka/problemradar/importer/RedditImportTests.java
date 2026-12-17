package com.mmrowka.problemradar.importer;

import static org.assertj.core.api.Assertions.assertThat;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;

/** Imports a small SQLite file with made-up data, built by the test with the reddit-search schema. */
@SpringBootTest(properties = "spring.ai.ollama.base-url=http://localhost:1")
@ActiveProfiles("import")
@Import(TestcontainersConfiguration.class)
class RedditImportTests {

    /** More than one batch. */
    private static final int BULK_COMMENTS = 2500;

    @TempDir
    static Path directory;

    @Autowired
    private RedditImporter importer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void sqlitePath(DynamicPropertyRegistry registry) throws Exception {
        // must exist before the context starts, because the "import" profile runs the import on startup
        createSource();
        registry.add("problem-radar.import.sqlite-path", () -> source().toString());
    }

    @BeforeEach
    void resetData() throws Exception {
        createSource();
        jdbcTemplate.execute("TRUNCATE posts, comments, problems, problem_posts CASCADE");
    }

    @Test
    void importsRowsAndCountsEverythingItChangesOrSkips() {
        ImportSummary summary = importer.run();

        assertThat(summary.tables()).containsExactly(
                new TableStats("posts", 5, 5, 0, 2, 1),
                new TableStats("comments", BULK_COMMENTS + 5, BULK_COMMENTS + 4, 1, 2, 0),
                new TableStats("problems", 2, 2, 0, 0, 0),
                new TableStats("problem_posts", 3, 1, 2, 0, 0));
        assertThat(count("posts")).isEqualTo(5);
        assertThat(count("comments")).isEqualTo(BULK_COMMENTS + 4);
        assertThat(count("problems")).isEqualTo(2);
        assertThat(count("problem_posts")).isEqualTo(1);
        assertThat(summary.format()).contains("posts", "comments", "problems", "problem_posts");
    }

    @Test
    void mapsColumns() {
        importer.run();

        Map<String, Object> post = jdbcTemplate.queryForMap("SELECT * FROM posts WHERE id = 'p1'");
        assertThat(post)
                .containsEntry("subreddit", "madeup")
                .containsEntry("title", "Invented title")
                .containsEntry("body", "Invented body")
                .containsEntry("score", 12)
                .containsEntry("comment_count", 3)
                .containsEntry("url", "https://example.com/p1")
                .containsEntry("duplicate_of", "p2")
                .doesNotContainValue("invented_author");
        OffsetDateTime createdAt = jdbcTemplate.queryForObject(
                "SELECT created_at FROM posts WHERE id = 'p1'", OffsetDateTime.class);
        assertThat(createdAt.toInstant()).isEqualTo(Instant.parse("2023-11-14T22:13:20Z"));

        assertThat(text("SELECT body FROM posts WHERE id = 'p2'")).isNull();
        assertThat(text("SELECT body FROM posts WHERE id = 'p3'")).isNull();
        assertThat(text("SELECT body FROM posts WHERE id = 'p4'")).isEmpty();
        assertThat(text("SELECT duplicate_of FROM posts WHERE id = 'p5'")).isNull();

        assertThat(text("SELECT parent_comment_id FROM comments WHERE id = 'c1'")).isNull();
        assertThat(text("SELECT parent_comment_id FROM comments WHERE id = 'c2'")).isEqualTo("c1");
        assertThat(text("SELECT parent_comment_id FROM comments WHERE id = 'c3'")).isEqualTo("notinfile");
        assertThat(text("SELECT body FROM comments WHERE id = 'c2'")).isNull();
        assertThat(text("SELECT body FROM comments WHERE id = 'c5'")).isNull();

        assertThat(text("SELECT merged_into::text FROM problems WHERE id = 1")).isEqualTo("2");
        assertThat(text("SELECT problem_id::text FROM problem_posts WHERE post_id = 'p1'")).isEqualTo("1");
    }

    @Test
    void secondRunUpdatesRowsWithoutDuplicates() throws Exception {
        importer.run();
        long comments = count("comments");
        changeSource("UPDATE posty SET glosy = 99 WHERE id = 'p1'");
        changeSource("UPDATE problem_posty SET problem_id = 2 WHERE post_id = 'p1'");

        importer.run();

        assertThat(count("posts")).isEqualTo(5);
        assertThat(count("comments")).isEqualTo(comments);
        assertThat(count("problems")).isEqualTo(2);
        assertThat(count("problem_posts")).isEqualTo(1);
        assertThat(text("SELECT score::text FROM posts WHERE id = 'p1'")).isEqualTo("99");
        assertThat(text("SELECT problem_id::text FROM problem_posts WHERE post_id = 'p1'")).isEqualTo("2");
    }

    @Test
    void doesNotChangeTheSourceFile() throws Exception {
        byte[] before = Files.readAllBytes(source());

        importer.run();

        assertThat(Files.readAllBytes(source())).isEqualTo(before);
    }

    private long count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private String text(String sql) {
        return jdbcTemplate.queryForObject(sql, String.class);
    }

    private static Path source() {
        return directory.resolve("reddit.db");
    }

    private static void createSource() throws IOException, SQLException {
        Files.deleteIfExists(source());
        changeSource("""
                CREATE TABLE posty (
                    id TEXT PRIMARY KEY, subreddit TEXT NOT NULL, tytul TEXT, tresc TEXT, autor TEXT,
                    utworzono INTEGER NOT NULL, glosy INTEGER, komentarze_liczba INTEGER, link TEXT,
                    pobrano TEXT, zestawy TEXT, frazy_trafione TEXT, duplikat_z TEXT);
                CREATE TABLE komentarze (
                    id TEXT PRIMARY KEY, post_id TEXT NOT NULL, rodzic_id TEXT, tresc TEXT, glosy INTEGER,
                    utworzono INTEGER);
                CREATE TABLE problemy (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, nazwa TEXT NOT NULL, opis TEXT, polaczony_z INTEGER);
                CREATE TABLE problem_posty (
                    problem_id INTEGER NOT NULL, post_id TEXT NOT NULL PRIMARY KEY, pierwotny_problem_id INTEGER);

                INSERT INTO posty (id, subreddit, tytul, tresc, autor, utworzono, glosy, komentarze_liczba, link,
                                   duplikat_z) VALUES
                    ('p1', 'madeup', 'Invented title', 'Invented body', 'invented_author', 1700000000, 12, 3,
                     'https://example.com/p1', 'p2'),
                    ('p2', 'madeup', 'Removed post', '[removed]', 'invented_author', 1700000001, 1, 0, NULL, NULL),
                    ('p3', 'madeup', 'Deleted post', '[deleted]', 'invented_author', 1700000002, 1, 0, NULL, NULL),
                    ('p4', 'madeup', 'Link post', '', 'invented_author', 1700000003, 1, 0, NULL, NULL),
                    ('p5', 'madeup', 'Broken duplicate', 'Text', 'invented_author', 1700000004, 1, 0, NULL, 'gone');
                INSERT INTO komentarze VALUES
                    ('c1', 'p1', 't3_p1', 'Top-level comment', 5, 1700000100),
                    ('c2', 'p1', 't1_c1', '[deleted]', 1, 1700000200),
                    ('c3', 'p1', 't1_notinfile', 'Reply to a comment that was never fetched', 1, 1700000300),
                    ('c4', 'gone', 't3_gone', 'Comment without a post', 1, 1700000400),
                    ('c5', 'p1', 't3_p1', '[ Removed by Reddit ]', 1, 1700000500);
                WITH RECURSIVE numbers(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM numbers WHERE n < %d)
                INSERT INTO komentarze SELECT 'bulk' || n, 'p4', 't3_p4', 'Comment ' || n, 0, 1700001000 + n FROM numbers;
                INSERT INTO problemy VALUES (1, 'Merged problem', 'Made up', 2), (2, 'Active problem', NULL, NULL);
                INSERT INTO problem_posty VALUES (1, 'p1', NULL), (1, 'gone', NULL), (77, 'p4', NULL);
                """.formatted(BULK_COMMENTS));
    }

    private static void changeSource(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + source());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
