package com.mmrowka.problemradar.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Checks against a real Ollama that a batch of texts gets its vectors back in the order of the texts.
 * {@link EmbeddingService} and {@link EmbeddingRepository} pair a chunk with its vector only by position,
 * and Spring AI's Embedding.getIndex() is just that position too, so this order is the only guarantee.
 * Needs Ollama with nomic-embed-text, so it is left out of the normal build:
 * {@code OLLAMA_BASE_URL=http://192.168.0.104:11434 ./gradlew ollamaTest}
 */
@Tag("ollama")
class OllamaEmbeddingOrderTests {

    private static final String DOCUMENT = "search_document: ";

    private final EmbeddingModel model = OllamaEmbeddingModel.builder()
            .ollamaApi(OllamaApi.builder()
                    .baseUrl(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"))
                    .build())
            .defaultOptions(OllamaEmbeddingOptions.builder().model("nomic-embed-text").build())
            .build();

    @Test
    void reversedInputGivesReversedVectors() {
        List<String> texts = List.of(
                DOCUMENT + "Zapier is too expensive for a small team",
                DOCUMENT + "My cat sleeps on the keyboard all day",
                DOCUMENT + "How do I export invoices from QuickBooks to a spreadsheet");

        List<float[]> forward = model.embed(texts);
        List<float[]> reversed = model.embed(texts.reversed());

        assertThat(forward).hasSize(3);
        for (int i = 0; i < 3; i++) {
            assertThat(similarity(forward.get(i), reversed.get(2 - i))).as("text %d", i).isGreaterThan(0.999);
        }
        // otherwise a swap could not be noticed
        assertThat(similarity(forward.get(0), forward.get(1))).isLessThan(0.9);
    }

    /** A full batch, at the sizes worth measuring for problem-radar.embedding.batch-size, against each text alone. */
    @ParameterizedTest(name = "batch of {0}")
    @ValueSource(ints = {8, 32, 128})
    void everyVectorOfABatchBelongsToItsText(int size) {
        List<String> texts = IntStream.range(0, size)
                .mapToObj(i -> DOCUMENT + TOPICS.get(i % TOPICS.size()) + " (post number " + i + ")")
                .toList();

        List<float[]> batch = model.embed(texts);
        List<float[]> single = texts.stream().map(model::embed).toList();

        assertThat(batch).hasSize(texts.size());
        for (int i = 0; i < texts.size(); i++) {
            int closest = closest(batch.get(i), single);
            assertThat(closest).as("closest single vector to batch vector %d", i).isEqualTo(i);
            assertThat(similarity(batch.get(i), single.get(i))).as("text %d", i).isGreaterThan(0.999);
        }
    }

    /** EmbeddingService.similarity uses the dot product as the cosine, which needs unit-length vectors. */
    @Test
    void vectorsFitTheColumnAndHaveUnitLength() {
        float[] vector = model.embed(DOCUMENT + "Zapier is too expensive");

        assertThat(vector).hasSize(EmbeddingRepository.DIMENSIONS);
        assertThat(EmbeddingService.similarity(vector, vector)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-3));
    }

    private static final List<String> TOPICS = List.of(
            "Zapier is too expensive for a small team",
            "My cat sleeps on the keyboard all day",
            "How do I export invoices from QuickBooks",
            "Looking for a cheaper alternative to Airtable",
            "Our CRM loses contacts after every sync",
            "Best way to learn Kubernetes in a month",
            "Recipe for sourdough bread without a scale",
            "n8n workflow fails when the webhook times out");

    private static int closest(float[] vector, List<float[]> candidates) {
        int best = -1;
        double bestSimilarity = -2;
        for (int j = 0; j < candidates.size(); j++) {
            double s = similarity(vector, candidates.get(j));
            if (s > bestSimilarity) {
                bestSimilarity = s;
                best = j;
            }
        }
        return best;
    }

    /** Cosine without assuming unit length, so this check does not depend on normalization. */
    private static double similarity(float[] a, float[] b) {
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        return dot / Math.sqrt(normA * normB);
    }
}
