package org.poc.rag.ask.application.port.out;

import org.poc.rag.ask.domain.Chunk;

public record EmbeddedChunk(Chunk chunk, float[] vector) {
}
