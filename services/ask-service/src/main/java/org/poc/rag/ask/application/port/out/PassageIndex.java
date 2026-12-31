package org.poc.rag.ask.application.port.out;

import java.util.List;
import java.util.Optional;
import org.poc.rag.ask.domain.Document;
import org.poc.rag.ask.domain.DocumentId;
import org.poc.rag.ask.domain.Passage;

public interface PassageIndex {

    /**
     * Puts the document in place of its older version, all of it or nothing.
     *
     * @return the new version, 1 for a new document
     */
    long replace(Document document, List<EmbeddedChunk> chunks);

    Optional<StoredDocument> find(DocumentId id);

    /** Does nothing when there is no such document. */
    void remove(DocumentId id);

    /** The nearest passages, best first. */
    List<Passage> search(float[] question, int limit);
}
