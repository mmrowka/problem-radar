package com.mmrowka.problemradar.importer;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.sqlite.SQLiteConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Copies posts, comments and problems from the reddit-search SQLite file to Postgres.
 * Everything is written in one transaction, so a failed import leaves Postgres unchanged.
 */
@Component
@Profile("import")
@Slf4j
public class RedditImporter {

    private static final int BATCH_SIZE = 1000;
    private static final Set<String> REMOVED_MARKERS = Set.of("[removed]", "[deleted]", "[ Removed by Reddit ]");
    private static final String COMMENT_PREFIX = "t1_";
    private static final String POST_PREFIX = "t3_";

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Path sqlitePath;

    public RedditImporter(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate,
                          @Value("${problem-radar.import.sqlite-path}") Path sqlitePath) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.sqlitePath = sqlitePath;
    }

    public ImportSummary run() {
        if (!Files.isRegularFile(sqlitePath)) {
            throw new IllegalStateException("SQLite file not found: " + sqlitePath + " (check REDDIT_SQLITE_PATH)");
        }
        Instant start = Instant.now();
        List<TableStats> tables = transactionTemplate.execute(status -> {
            try (Connection source = openReadOnly()) {
                return copyAll(source);
            } catch (SQLException e) {
                throw new IllegalStateException("Cannot read SQLite file " + sqlitePath, e);
            }
        });
        return new ImportSummary(tables, Duration.between(start, Instant.now()));
    }

    private Connection openReadOnly() throws SQLException {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        Connection connection = config.createConnection("jdbc:sqlite:" + sqlitePath);
        // one read transaction: all tables come from the same snapshot, even if reddit-search is writing
        connection.setAutoCommit(false);
        return connection;
    }

    private List<TableStats> copyAll(Connection source) throws SQLException {
        Set<Object> postIds = readIds(source, "posty");
        Set<Object> problemIds = readIds(source, "problemy");
        return List.of(
                copyPosts(source, postIds),
                copyComments(source, postIds),
                copyProblems(source, problemIds),
                copyProblemPosts(source, postIds, problemIds));
    }

    private TableStats copyPosts(Connection source, Set<Object> postIds) throws SQLException {
        return copy(source, "posts",
                """
                SELECT id, subreddit, tytul, tresc, utworzono, glosy, komentarze_liczba, link, duplikat_z
                FROM posty""",
                """
                INSERT INTO posts (id, subreddit, title, body, created_at, score, comment_count, url, duplicate_of)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    subreddit = excluded.subreddit, title = excluded.title, body = excluded.body,
                    created_at = excluded.created_at, score = excluded.score,
                    comment_count = excluded.comment_count, url = excluded.url,
                    duplicate_of = excluded.duplicate_of""",
                (row, counter) -> {
                    String id = row.getString("id");
                    if (id == null) {
                        return null;
                    }
                    return new Object[]{id, row.getString("subreddit"), row.getString("tytul"),
                            body(row, counter), timestamp(row, "utworzono"), row.getObject("glosy"),
                            row.getObject("komentarze_liczba"), row.getString("link"),
                            existing(row.getString("duplikat_z"), postIds, counter)};
                });
    }

    private TableStats copyComments(Connection source, Set<Object> postIds) throws SQLException {
        return copy(source, "comments",
                "SELECT id, post_id, rodzic_id, tresc, glosy, utworzono FROM komentarze",
                """
                INSERT INTO comments (id, post_id, parent_comment_id, body, score, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    post_id = excluded.post_id, parent_comment_id = excluded.parent_comment_id,
                    body = excluded.body, score = excluded.score, created_at = excluded.created_at""",
                (row, counter) -> {
                    String id = row.getString("id");
                    String postId = row.getString("post_id");
                    if (id == null || !postIds.contains(postId)) {
                        return null;
                    }
                    return new Object[]{id, postId, parentCommentId(row.getString("rodzic_id")),
                            body(row, counter), row.getObject("glosy"), timestamp(row, "utworzono")};
                });
    }

    private TableStats copyProblems(Connection source, Set<Object> problemIds) throws SQLException {
        return copy(source, "problems",
                "SELECT id, nazwa, opis, polaczony_z FROM problemy",
                """
                INSERT INTO problems (id, name, description, merged_into)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    name = excluded.name, description = excluded.description, merged_into = excluded.merged_into""",
                (row, counter) -> new Object[]{row.getObject("id"), row.getString("nazwa"), row.getString("opis"),
                        existing(row.getObject("polaczony_z"), problemIds, counter)});
    }

    private TableStats copyProblemPosts(Connection source, Set<Object> postIds, Set<Object> problemIds)
            throws SQLException {
        return copy(source, "problem_posts",
                "SELECT post_id, problem_id FROM problem_posty",
                """
                INSERT INTO problem_posts (post_id, problem_id)
                VALUES (?, ?)
                ON CONFLICT (post_id) DO UPDATE SET problem_id = excluded.problem_id""",
                (row, counter) -> {
                    String postId = row.getString("post_id");
                    Object problemId = row.getObject("problem_id");
                    if (!postIds.contains(postId) || !problemIds.contains(problemId)) {
                        return null;
                    }
                    return new Object[]{postId, problemId};
                });
    }

    private TableStats copy(Connection source, String table, String select, String upsert, RowMapper mapper)
            throws SQLException {
        log.info("Importing {}", table);
        Counter counter = new Counter();
        List<Object[]> batch = new ArrayList<>(BATCH_SIZE);
        try (Statement statement = source.createStatement(); ResultSet row = statement.executeQuery(select)) {
            while (row.next()) {
                counter.read++;
                Object[] values = mapper.map(row, counter);
                if (values == null) {
                    counter.skipped++;
                    continue;
                }
                batch.add(values);
                if (batch.size() == BATCH_SIZE) {
                    counter.saved += save(upsert, batch);
                    batch.clear();
                }
            }
        }
        if (!batch.isEmpty()) {
            counter.saved += save(upsert, batch);
        }
        return new TableStats(table, counter.read, counter.saved, counter.skipped, counter.removedBodies,
                counter.clearedReferences);
    }

    private long save(String upsert, List<Object[]> batch) {
        long saved = 0;
        for (int count : jdbcTemplate.batchUpdate(upsert, batch)) {
            saved += count;
        }
        return saved;
    }

    private static Set<Object> readIds(Connection source, String table) throws SQLException {
        Set<Object> ids = new HashSet<>();
        try (Statement statement = source.createStatement();
             ResultSet row = statement.executeQuery("SELECT id FROM " + table + " WHERE id IS NOT NULL")) {
            while (row.next()) {
                ids.add(row.getObject(1));
            }
        }
        return ids;
    }

    private static String body(ResultSet row, Counter counter) throws SQLException {
        String body = row.getString("tresc");
        if (body != null && REMOVED_MARKERS.contains(body.strip())) {
            counter.removedBodies++;
            return null;
        }
        return body;
    }

    private static Object existing(Object reference, Set<Object> ids, Counter counter) {
        if (reference == null || ids.contains(reference)) {
            return reference;
        }
        counter.clearedReferences++;
        return null;
    }

    /** Reddit marks a reply to a comment with "t1_" and a reply to the post itself with "t3_". */
    private static String parentCommentId(String parentId) {
        if (parentId == null || parentId.startsWith(POST_PREFIX)) {
            return null;
        }
        return parentId.startsWith(COMMENT_PREFIX) ? parentId.substring(COMMENT_PREFIX.length()) : parentId;
    }

    /** The source keeps dates as Unix seconds. */
    private static OffsetDateTime timestamp(ResultSet row, String column) throws SQLException {
        Object seconds = row.getObject(column);
        return seconds == null
                ? null
                : Instant.ofEpochSecond(((Number) seconds).longValue()).atOffset(ZoneOffset.UTC);
    }

    /** Maps a source row to insert parameters, or returns null to skip (and count) the row. */
    @FunctionalInterface
    private interface RowMapper {
        Object[] map(ResultSet row, Counter counter) throws SQLException;
    }

    private static class Counter {
        private long read;
        private long saved;
        private long skipped;
        private long removedBodies;
        private long clearedReferences;
    }
}
