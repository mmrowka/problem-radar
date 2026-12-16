package com.mmrowka.problemradar.posts;

import static org.assertj.core.api.Assertions.assertThat;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** Counts made-up posts in a Testcontainers database. Does not need Ollama. */
@SpringBootTest(properties = {
        "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Import(TestcontainersConfiguration.class)
class PostsRepositoryTests {

    @Autowired
    private PostsRepository postsRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetPosts() {
        // not TRUNCATE: other tables have foreign keys to posts
        jdbcTemplate.update("DELETE FROM posts");
        insertPost("p1", "Zapier is too expensive", null);
        insertPost("p2", "Learning node_js at work", null);
        insertPost("p3", "Learning node.js at work", null);
        insertPost("p4", "Invoices take 50% of my week", null);
        insertPost("p5", "Airtable sync keeps failing", null);
        insertPost("p6", "Airtable sync keeps failing", "p5");
    }

    @Test
    void ignoresCase() {
        assertThat(postsRepository.countPosts("zapier")).isEqualTo(1);
    }

    @Test
    void treatsUnderscoreLiterally() {
        // as a wildcard, "_" would also match "node.js" and give 2
        assertThat(postsRepository.countPosts("node_js")).isEqualTo(1);
    }

    @Test
    void treatsPercentLiterally() {
        // as a wildcard, "%" would match every title
        assertThat(postsRepository.countPosts("%")).isEqualTo(1);
    }

    @Test
    void skipsDuplicates() {
        assertThat(postsRepository.countPosts("airtable")).isEqualTo(1);
    }

    @Test
    void returnsZeroWhenNothingMatches() {
        assertThat(postsRepository.countPosts("no such phrase")).isZero();
    }

    private void insertPost(String id, String title, String duplicateOf) {
        jdbcTemplate.update("""
                INSERT INTO posts (id, subreddit, title, created_at, duplicate_of)
                VALUES (?, 'madeup', ?, now(), ?)
                """, id, title, duplicateOf);
    }
}
