package com.mmrowka.problemradar.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mmrowka.problemradar.TestcontainersConfiguration;
import com.mmrowka.problemradar.chunking.model.EmbeddingChunk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Reads and saves made-up chunks in a Testcontainers database. Does not need Ollama. */
@SpringBootTest(properties = {
        "spring.ai.ollama.base-url=http://localhost:1",
        "spring.ai.ollama.init.pull-model-strategy=never"
})
@Import(TestcontainersConfiguration.class)
class EmbeddingRepositoryTests {

    private static final int DIMENSIONS = 768;

    @Autowired
    private EmbeddingRepository embeddingRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetData() {
        jdbcTemplate.execute("TRUNCATE posts CASCADE");
        jdbcTemplate.update("""
                INSERT INTO posts (id, subreddit, title, created_at) VALUES ('p1', 'madeup', 'Invented', now())""");
        for (int i = 1; i <= 5; i++) {
            insertChunk(id(i), i, "content " + i);
        }
        jdbcTemplate.update("UPDATE chunks SET embedding = ?::vector WHERE id = ?", vectorText(9), id(3));
    }

    @Test
    void readsChunksWithoutEmbeddingInBatchesOrderedById() {
        List<EmbeddingChunk> first = embeddingRepository.findWithoutEmbedding(EmbeddingRepository.FIRST, 2);
        List<EmbeddingChunk> second = embeddingRepository.findWithoutEmbedding(first.getLast().id(), 2);
        List<EmbeddingChunk> third = embeddingRepository.findWithoutEmbedding(second.getLast().id(), 2);

        assertThat(first).containsExactly(chunk(1), chunk(2));
        assertThat(second).containsExactly(chunk(4), chunk(5));
        assertThat(third).isEmpty();
    }

    @Test
    void countsChunksWithoutEmbedding() {
        assertThat(embeddingRepository.countWithoutEmbedding()).isEqualTo(4);
    }

    @Test
    void readsEverythingInOneBatchWhenTheLimitIsLarger() {
        assertThat(embeddingRepository.findWithoutEmbedding(EmbeddingRepository.FIRST, 100))
                .containsExactly(chunk(1), chunk(2), chunk(4), chunk(5));
    }

    @Test
    void savesEmbeddings() {
        List<EmbeddingChunk> batch = List.of(chunk(1), chunk(2));

        int saved = embeddingRepository.saveEmbeddings(batch, List.of(vector(1), vector(2)));

        assertThat(saved).isEqualTo(2);
        assertThat(storedVector(1)).containsExactly(vector(1));
        assertThat(storedVector(2)).containsExactly(vector(2));
        assertThat(embeddingRepository.findWithoutEmbedding(EmbeddingRepository.FIRST, 100))
                .containsExactly(chunk(4), chunk(5));
    }

    @Test
    void keepsFractionsOfTheVector() {
        float[] vector = new float[DIMENSIONS];
        vector[0] = -0.0123456f;
        vector[DIMENSIONS - 1] = 0.98765f;

        embeddingRepository.saveEmbeddings(List.of(chunk(1)), List.of(vector));

        assertThat(storedVector(1)).containsExactly(vector);
    }

    @Test
    void doesNotSaveAChunkWhoseContentChangedAfterItWasRead() {
        List<EmbeddingChunk> batch = embeddingRepository.findWithoutEmbedding(EmbeddingRepository.FIRST, 2);
        jdbcTemplate.update("UPDATE chunks SET content = 'new content' WHERE id = ?", id(2));

        int saved = embeddingRepository.saveEmbeddings(batch, List.of(vector(1), vector(2)));

        assertThat(saved).isEqualTo(1);
        assertThat(storedVector(2)).isNull();
    }

    @Test
    void savesABatchInOneTransaction() {
        float[] broken = vector(2);
        broken[0] = Float.NaN; // pgvector refuses NaN, so the second row fails

        assertThatThrownBy(() -> embeddingRepository.saveEmbeddings(List.of(chunk(1), chunk(2)),
                List.of(vector(1), broken)))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(storedVector(1)).as("the first row of the failed batch").isNull();
    }

    @Test
    void rejectsADifferentNumberOfEmbeddingsAndChunks() {
        assertThatThrownBy(() -> embeddingRepository.saveEmbeddings(List.of(chunk(1), chunk(2)), List.of(vector(1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(storedVector(1)).isNull();
    }

    private void insertChunk(UUID id, int order, String content) {
        jdbcTemplate.update("""
                INSERT INTO chunks (id, post_id, chunk_type, order_number, content)
                VALUES (?, 'p1', 'POST', ?, ?)""", id, order, content);
    }

    private float[] storedVector(int i) {
        return jdbcTemplate.queryForObject("SELECT embedding::real[] FROM chunks WHERE id = ?",
                (row, n) -> {
                    java.sql.Array array = row.getArray(1);
                    if (array == null) {
                        return null;
                    }
                    Float[] values = (Float[]) array.getArray();
                    float[] result = new float[values.length];
                    for (int j = 0; j < values.length; j++) {
                        result[j] = values[j];
                    }
                    return result;
                }, id(i));
    }

    private static EmbeddingChunk chunk(int i) {
        return EmbeddingChunk.builder().id(id(i)).content("content " + i).build();
    }

    /** Fixed ids, so the order by id is known. */
    private static UUID id(int i) {
        return UUID.fromString("00000000-0000-4000-8000-%012d".formatted(i));
    }

    private static float[] vector(float value) {
        float[] vector = new float[DIMENSIONS];
        Arrays.fill(vector, value);
        return vector;
    }

    private static String vectorText(float value) {
        return Arrays.toString(vector(value)).replace(" ", "");
    }
}
