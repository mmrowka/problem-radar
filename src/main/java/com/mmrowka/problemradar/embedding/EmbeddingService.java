package com.mmrowka.problemradar.embedding;

import com.mmrowka.problemradar.chunking.model.EmbeddingChunk;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Embeddings through Spring AI's {@link EmbeddingModel}: the Ollama address comes from the active profile
 * and the model from spring.ai.ollama.embedding.options.model. nomic-embed-text needs the
 * "search_document: " and "search_query: " prefixes.
 * The number of texts per model call is problem-radar.embedding.batch-size, so it can be measured
 * at different sizes without a rebuild.
 */
@Service
@Slf4j
public class EmbeddingService {

    private static final String DOCUMENT_PREFIX = "search_document: ";
    private static final String QUERY_PREFIX = "search_query: ";

    private final EmbeddingRepository embeddingRepository;
    private final EmbeddingModel embeddingModel;
    private final int batchSize;

    public EmbeddingService(EmbeddingRepository embeddingRepository, EmbeddingModel embeddingModel,
                            @Value("${problem-radar.embedding.batch-size}") int batchSize) {
        if (batchSize < 1) {
            throw new IllegalArgumentException(
                    "problem-radar.embedding.batch-size must be at least 1, got " + batchSize);
        }
        this.embeddingRepository = embeddingRepository;
        this.embeddingModel = embeddingModel;
        this.batchSize = batchSize;
    }

    /**
     * Embeds every chunk that has no embedding yet, batch-size chunks per model call.
     * Not one transaction: each batch is saved as soon as the model returns, so a stopped run keeps its work.
     *
     * @return how many chunks got an embedding
     */
    public long process() {
        long saved = 0;
        UUID lastId = EmbeddingRepository.FIRST;
        while (true) {
            List<EmbeddingChunk> batch = embeddingRepository.findWithoutEmbedding(lastId, batchSize);
            if (batch.isEmpty()) {
                return saved;
            }

            List<float[]> embeddings = embedBatch(batch.stream().map(EmbeddingChunk::content).toList());
            saved += embeddingRepository.saveEmbeddings(batch, embeddings);
            lastId = batch.getLast().id();
            log.info("Embedded {} chunks", saved);
        }
    }

    /** Vectors of the documents, in the same order, batch-size documents per model call. */
    public List<float[]> embedDocuments(List<String> documents) {
        List<float[]> result = new ArrayList<>(documents.size());
        for (int i = 0; i < documents.size(); i += batchSize) {
            result.addAll(embedBatch(documents.subList(i, Math.min(i + batchSize, documents.size()))));
        }
        return result;
    }

    /** Vector of a user's question. */
    public float[] embedQuery(String query) {
        float[] embedding = embeddingModel.embed(QUERY_PREFIX + query);
        checkDimensions(embedding, 0);
        return embedding;
    }

    /** Ollama returns normalized vectors, so the dot product is the cosine similarity. */
    public static double similarity(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private List<float[]> embedBatch(List<String> documents) {
        List<float[]> embeddings = embeddingModel.embed(documents.stream().map(d -> DOCUMENT_PREFIX + d).toList());
        if (embeddings.size() != documents.size()) {
            throw new IllegalStateException(
                    "Model returned %d embeddings for %d documents".formatted(embeddings.size(), documents.size()));
        }
        for (int i = 0; i < embeddings.size(); i++) {
            checkDimensions(embeddings.get(i), i);
        }
        return embeddings;
    }

    /** Fails before anything is saved, with the model and the column named, instead of a pgvector error. */
    private static void checkDimensions(float[] embedding, int index) {
        int dimensions = embedding == null ? 0 : embedding.length;
        if (dimensions != EmbeddingRepository.DIMENSIONS) {
            throw new IllegalStateException(
                    "Embedding %d has %d dimensions, the chunks.embedding column needs %d (check the embedding model)"
                            .formatted(index, dimensions, EmbeddingRepository.DIMENSIONS));
        }
    }
}
