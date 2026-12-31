package org.poc.rag.ask.domain;

/** @param similarity cosine similarity to the question, 1 is the same direction */
public record Passage(String documentId, String title, String source, int position, String text, double similarity) {
}
