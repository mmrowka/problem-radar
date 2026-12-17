package com.mmrowka.problemradar;

import static org.assertj.core.api.Assertions.assertThat;

import com.mmrowka.problemradar.chunking.ChunkingRunner;
import com.mmrowka.problemradar.importer.RedditImportRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Starts the full context against a Testcontainers pgvector database.
 * Must not need Ollama (CI has none): the base URL points at a closed port,
 * so any model call during startup (e.g. a model pull) fails this test.
 */
@SpringBootTest(properties = {
        "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Import(TestcontainersConfiguration.class)
class ProblemRadarApplicationTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectProvider<RedditImportRunner> importRunner;

    @Autowired
    private ObjectProvider<ChunkingRunner> chunkingRunner;

    @Test
    void normalStartDoesNotRunTheImport() {
        assertThat(importRunner.getIfAvailable()).isNull();
    }

    @Test
    void normalStartDoesNotRunChunking() {
        assertThat(chunkingRunner.getIfAvailable()).isNull();
    }

    @Test
    void contextStartsAndVectorExtensionIsInstalled() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pg_extension WHERE extname = 'vector'", Integer.class);

        assertThat(count).isEqualTo(1);
    }
}
