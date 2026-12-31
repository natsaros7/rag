package org.poc.rag.ask.application.port.out;

public record StoredDocument(String id, long version, String title, String source, int chunks) {
}
