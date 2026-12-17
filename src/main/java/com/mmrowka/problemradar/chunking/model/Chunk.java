package com.mmrowka.problemradar.chunking.model;

import lombok.Builder;

import java.util.UUID;

@Builder
public record Chunk(UUID id, ChunkType chunkType, int orderNumber, String chunk) {
}
