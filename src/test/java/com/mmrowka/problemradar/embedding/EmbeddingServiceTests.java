package com.mmrowka.problemradar.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/** Embeds made-up chunks in a Testcontainers database, with a mocked model instead of Ollama. */
@SpringBootTest(properties = {
        "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.ollama.init.pull-model-strategy=never",
        "problem-radar.embedding.batch-size=" + EmbeddingServiceTests.BATCH
})
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class EmbeddingServiceTests {

    /** Not the default 32, to show the setting is used. */
    static final int BATCH = 10;

    /** Two full batches and one of 6. */
    private static final int CHUNKS = 2 * BATCH + 6;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @Autowired
    private EmbeddingService embeddingService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetData() {
        jdbcTemplate.execute("TRUNCATE posts CASCADE");
        jdbcTemplate.update("""
                INSERT INTO posts (id, subreddit, title, created_at) VALUES ('p1', 'madeup', 'Invented', now())""");
        for (int i = 0; i < CHUNKS; i++) {
            jdbcTemplate.update("""
                    INSERT INTO chunks (id, post_id, chunk_type, order_number, content)
                    VALUES (?, 'p1', 'POST', ?, ?)""", UUID.randomUUID(), i, "content " + i);
        }
        returnVectorsOfLength(EmbeddingRepository.DIMENSIONS);
    }

    @Test
    @SuppressWarnings("unchecked")
    void embedsAllChunksInBatchesOfTheConfiguredSize() {
        long saved = embeddingService.process();

        ArgumentCaptor<List<String>> batches = ArgumentCaptor.forClass(List.class);
        verify(embeddingModel, times(3)).embed(batches.capture());
        assertThat(batches.getAllValues()).extracting(List::size).containsExactly(BATCH, BATCH, 6);
        assertThat(batches.getAllValues()).allSatisfy(batch ->
                assertThat(batch).allSatisfy(text -> assertThat(text).startsWith("search_document: content ")));

        assertThat(saved).isEqualTo(CHUNKS);
        assertThat(chunksWithoutEmbedding()).isZero();
    }

    @Test
    void logsTheTotalAtTheStartAndASummaryAtTheEnd(CapturedOutput output) {
        embeddingService.process();

        assertThat(output.getOut())
                .contains("Embedding " + CHUNKS + " chunks, " + BATCH + " per model call")
                .containsPattern("Embedded " + CHUNKS + " of " + CHUNKS + " chunks in \\d+s, [0-9.]+ chunks/s, 0 left");
    }

    @Test
    void doesNothingWhenEveryChunkHasAnEmbedding() {
        embeddingService.process();

        assertThat(embeddingService.process()).isZero();
        verify(embeddingModel, times(3)).embed(anyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void embedsDocumentsInBatchesInTheSameOrder() {
        List<String> documents = IntStream.range(0, 25).mapToObj(i -> "doc " + i).toList();
        // the first number of each vector says which document it belongs to
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            List<String> texts = call.getArgument(0);
            return texts.stream().map(text -> {
                float[] vector = new float[EmbeddingRepository.DIMENSIONS];
                vector[0] = Float.parseFloat(text.substring(text.lastIndexOf(' ') + 1));
                return vector;
            }).toList();
        });

        List<float[]> embeddings = embeddingService.embedDocuments(documents);

        assertThat(embeddings).extracting(vector -> (int) vector[0])
                .containsExactlyElementsOf(IntStream.range(0, 25).boxed().toList());
        ArgumentCaptor<List<String>> batches = ArgumentCaptor.forClass(List.class);
        verify(embeddingModel, times(3)).embed(batches.capture());
        assertThat(batches.getAllValues()).extracting(List::size).containsExactly(BATCH, BATCH, 5);
        assertThat(batches.getAllValues().getFirst().getFirst()).isEqualTo("search_document: doc 0");
    }

    @Test
    void embedsAQueryWithTheQueryPrefix() {
        float[] vector = new float[EmbeddingRepository.DIMENSIONS];
        when(embeddingModel.embed(anyString())).thenReturn(vector);

        assertThat(embeddingService.embedQuery("too expensive")).isSameAs(vector);
        verify(embeddingModel).embed("search_query: too expensive");
    }

    @Test
    void failsWhenTheModelReturnsAWrongNumberOfEmbeddings() {
        when(embeddingModel.embed(anyList())).thenReturn(List.of(new float[EmbeddingRepository.DIMENSIONS]));

        assertThatThrownBy(() -> embeddingService.process()).isInstanceOf(IllegalStateException.class);
        assertThat(chunksWithoutEmbedding()).isEqualTo(CHUNKS);
    }

    @Test
    void failsBeforeSavingWhenAVectorHasTheWrongDimensions() {
        returnVectorsOfLength(1024);

        assertThatThrownBy(() -> embeddingService.process())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1024 dimensions")
                .hasMessageContaining("needs 768");
        assertThat(chunksWithoutEmbedding()).isEqualTo(CHUNKS);
    }

    @Test
    void failsWhenOnlyOneVectorOfTheBatchHasTheWrongDimensions() {
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            List<?> texts = call.getArgument(0);
            return IntStream.range(0, texts.size())
                    .mapToObj(i -> new float[i == 3 ? 767 : EmbeddingRepository.DIMENSIONS])
                    .toList();
        });

        assertThatThrownBy(() -> embeddingService.process())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Embedding 3 has 767 dimensions");
        assertThat(chunksWithoutEmbedding()).isEqualTo(CHUNKS);
    }

    @Test
    void namesTheChunkIdsOfTheFailedBatchInOrder() {
        List<String> firstBatch = jdbcTemplate.queryForList(
                "SELECT id::text FROM chunks ORDER BY id LIMIT " + BATCH, String.class);
        when(embeddingModel.embed(anyList())).thenThrow(new RuntimeException("Ollama is down"));

        assertThatThrownBy(() -> embeddingService.process())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("batch of " + BATCH + " chunks")
                .hasMessageContaining("[" + String.join(", ", firstBatch) + "]")
                .hasMessageEndingWith(": Ollama is down")
                .hasRootCauseMessage("Ollama is down");
    }

    @Test
    void failsWhenAQueryVectorHasTheWrongDimensions() {
        when(embeddingModel.embed(anyString())).thenReturn(new float[384]);

        assertThatThrownBy(() -> embeddingService.embedQuery("too expensive"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("384 dimensions");
    }

    @Test
    void doesNotCallTheModelWithoutChunks() {
        jdbcTemplate.execute("TRUNCATE posts CASCADE");

        assertThat(embeddingService.process()).isZero();
        verify(embeddingModel, never()).embed(anyList());
    }

    @Test
    void rejectsABatchSizeBelowOne() {
        assertThatThrownBy(() -> new EmbeddingService(null, embeddingModel, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch-size");
    }

    private void returnVectorsOfLength(int length) {
        when(embeddingModel.embed(anyList())).thenAnswer(call -> {
            List<?> texts = call.getArgument(0);
            return texts.stream().map(text -> new float[length]).toList();
        });
    }

    private long chunksWithoutEmbedding() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM chunks WHERE embedding IS NULL", Long.class);
    }
}
