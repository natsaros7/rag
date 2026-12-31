package org.poc.rag.ask.adapter.out.postgres;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.poc.rag.ask.application.port.out.EmbeddedChunk;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.application.port.out.StoredDocument;
import org.poc.rag.ask.domain.Document;
import org.poc.rag.ask.domain.DocumentId;
import org.poc.rag.ask.domain.Passage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class PostgresPassageIndex implements PassageIndex {

    /** The inner query stands alone so that the vector index can answer it. */
    static final String SEARCH = """
            select n.document_id, d.title, d.source, n.position, n.text, 1 - n.distance as similarity
            from (
                select document_id, position, text, embedding <=> :question::vector as distance
                from chunk order by embedding <=> :question::vector limit :limit
            ) n join document d on d.id = n.document_id
            order by n.distance, n.document_id, n.position""";

    private final JdbcClient jdbc;

    PostgresPassageIndex(final JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(timeout = 5) // after up to 50 s of embedding, the edge gives up at 60 s
    public long replace(final Document document, final List<EmbeddedChunk> chunks) {
        // first, because its row lock makes a second writer of the same document wait
        final var version = jdbc.sql("""
                insert into document (id, version, title, source, updated_at)
                values (:id, 1, :title, :source, now())
                on conflict (id) do update set version = document.version + 1,
                    title = excluded.title, source = excluded.source, updated_at = excluded.updated_at
                returning version""")
                .param("id", document.id().value())
                .param("title", document.title())
                .param("source", document.source())
                .query(Long.class).single();
        jdbc.sql("delete from chunk where document_id = :id").param("id", document.id().value()).update();
        jdbc.sql("""
                insert into chunk (document_id, position, text, embedding)
                select :id, c.position - 1, c.text, c.embedding::vector
                from unnest(:texts::text[], :embeddings::text[]) with ordinality as c (text, embedding, position)""")
                .param("id", document.id().value())
                .param("texts", chunks.stream().map(c -> c.chunk().text()).toArray(String[]::new))
                .param("embeddings", chunks.stream().map(c -> Arrays.toString(c.vector())).toArray(String[]::new))
                .update();
        return version;
    }

    @Override
    public Optional<StoredDocument> find(final DocumentId id) {
        return jdbc.sql("""
                select id, version, title, source,
                    (select count(*) from chunk where document_id = document.id) as chunks
                from document where id = :id""")
                .param("id", id.value())
                .query(StoredDocument.class).optional();
    }

    @Override
    public void remove(final DocumentId id) {
        jdbc.sql("delete from document where id = :id").param("id", id.value()).update();
    }

    @Override
    public List<Passage> search(final float[] question, final int limit) {
        return jdbc.sql(SEARCH)
                .param("question", Arrays.toString(question))
                .param("limit", limit)
                .query(Passage.class).list();
    }
}
