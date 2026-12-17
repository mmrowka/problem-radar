package com.mmrowka.problemradar.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

/**
 * The "embed" profile with a mocked model instead of Ollama. The runner already ran once at startup,
 * on an empty database; each test fills the table and runs it again.
 */
@SpringBootTest(properties = {
        "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@ActiveProfiles("embed")
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class EmbeddingRunnerTests {

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @Autowired
    private EmbeddingRunner embeddingRunner;

    @Autowired
    private EmbeddingRepository embeddingRepository;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetData() {
        jdbcTemplate.execute("TRUNCATE posts CASCADE");
        jdbcTemplate.update("""
                INSERT INTO posts (id, subreddit, title, created_at) VALUES ('p1', 'madeup', 'Invented', now())""");
        for (int i = 0; i < 5; i++) {
            jdbcTemplate.update("""
                    INSERT INTO chunks (id, post_id, chunk_type, order_number, content)
                    VALUES (?, 'p1', 'POST', ?, ?)""", UUID.randomUUID(), i, "content " + i);
        }
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            List<?> texts = call.getArgument(0);
            return texts.stream().map(text -> new float[EmbeddingRepository.DIMENSIONS]).toList();
        });
    }

    @Test
    void startsNoWebServer() {
        assertThat(context).isNotInstanceOf(WebApplicationContext.class);
    }

    @Test
    void embedsTheChunksAndReportsTheTable() {
        EmbeddingSummary summary = embeddingRunner.embed();

        assertThat(summary.embedded()).isEqualTo(5);
        assertThat(summary.table().withEmbedding()).isEqualTo(5);
        assertThat(summary.table().withoutEmbedding()).isZero();
        assertThat(summary.table().dataBytes()).isPositive();
        assertThat(summary.table().indexBytes()).isPositive();
    }

    @Test
    void countsChunksLeftWithoutEmbedding() {
        embeddingRunner.embed();
        jdbcTemplate.update("UPDATE chunks SET embedding = NULL WHERE order_number < 2");

        ChunksTableState table = embeddingRepository.tableState();

        assertThat(table.withEmbedding()).isEqualTo(3);
        assertThat(table.withoutEmbedding()).isEqualTo(2);
    }

    @Test
    void logsTheSummaryWithTheTableSize(CapturedOutput output) throws Exception {
        embeddingRunner.run(null);

        assertThat(output.getOut())
                .contains("Embedding finished in")
                .contains("embedded now:        5")
                .contains("with embedding:      5")
                .contains("without embedding:   0")
                .containsPattern("chunks table size:   [0-9.]+ [kMG]?B \\(data [0-9.]+ [kMG]?B, indexes [0-9.]+ [kMG]?B\\)");
    }
}
