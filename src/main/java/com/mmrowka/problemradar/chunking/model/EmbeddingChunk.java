package com.mmrowka.problemradar.chunking.model;

import lombok.Builder;

import java.util.UUID;

@Builder
public record EmbeddingChunk(UUID id, String content) {
}
