package org.poc.rag.ask.adapter.in.web;

import org.poc.rag.ask.application.StoreDocument;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.application.port.out.StoredDocument;
import org.poc.rag.ask.domain.Document;
import org.poc.rag.ask.domain.DocumentId;
import org.poc.rag.ask.domain.InvalidInputException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/documents/{id}")
class DocumentController {

    private final StoreDocument storeDocument;
    private final PassageIndex index;

    DocumentController(final StoreDocument storeDocument, final PassageIndex index) {
        this.storeDocument = storeDocument;
        this.index = index;
    }

    @PutMapping
    Stored put(@PathVariable final String id, @RequestBody final DocumentBody body) {
        if (body.groups() != null) {
            throw new InvalidInputException("groups are not supported yet, the document would be readable by everyone");
        }
        final var document = new Document(new DocumentId(id), body.title(), body.text(), body.source());
        return new Stored(id, storeDocument.store(document));
    }

    @GetMapping
    StoredDocument get(@PathVariable final String id) {
        return index.find(new DocumentId(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no such document"));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable final String id) {
        index.remove(new DocumentId(id));
    }

    /** @param groups here only to be refused: an unknown field would be dropped without a word */
    record DocumentBody(String title, String text, String source, Object groups) {
    }

    record Stored(String id, long version) {
    }
}
