package org.poc.rag.ask.adapter.out.postgres;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;

import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poc.rag.ask.TestcontainersConfiguration;
import org.poc.rag.ask.application.port.out.EmbeddedChunk;
import org.poc.rag.ask.application.port.out.PassageIndex;
import org.poc.rag.ask.domain.Chunk;
import org.poc.rag.ask.domain.Document;
import org.poc.rag.ask.domain.DocumentId;
import org.poc.rag.ask.domain.Passage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.TransactionTemplate;

/** Sequential scans are off in this context, so that the vector index answers and not a scan of the small test table. */
@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql="
        + "set hnsw.iterative_scan = strict_order; set hnsw.ef_search = 100; set enable_seqscan = off; set enable_sort = off")
@Import(TestcontainersConfiguration.class)
class PassageIndexIT {

    private static final int DIMENSIONS = 384;

    @Autowired
    private PassageIndex index;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transactions;

    @BeforeEach
    void empty() {
        jdbc.sql("delete from document").update();
    }

    @Test
    void should_leaveOnlyNewChunks_when_documentIsReplaced() {
        assertThat(index.replace(document("a", "Old"), chunks("one", "two", "three"))).isEqualTo(1);
        assertThat(index.replace(document("a", "New"), chunks("four", "five"))).isEqualTo(2);

        assertThat(index.find(new DocumentId("a"))).hasValueSatisfying(stored -> {
            assertThat(stored.version()).isEqualTo(2);
            assertThat(stored.title()).isEqualTo("New");
            assertThat(stored.source()).isEqualTo("slack");
            assertThat(stored.chunks()).isEqualTo(2);
        });
        assertThat(index.search(vector(1), 50)).extracting(Passage::text).containsExactlyInAnyOrder("four", "five");
        assertThat(index.search(vector(1), 50)).extracting(Passage::position).containsExactlyInAnyOrder(0, 1);
    }

    @Test
    void should_keepOldDocument_when_lastChunkFails() {
        index.replace(document("a", "Old"), chunks("one"));
        final var broken = List.of(new EmbeddedChunk(new Chunk("two"), vector(2)),
                new EmbeddedChunk(new Chunk("three"), new float[] {1}));
        assertThatThrownBy(() -> index.replace(document("a", "New"), broken)).isInstanceOf(DataAccessException.class);

        assertThat(index.find(new DocumentId("a")).orElseThrow().title()).isEqualTo("Old");
        assertThat(index.search(vector(1), 50)).extracting(Passage::text).containsExactly("one");
    }

    @Test
    void should_keepOneWholeVersion_when_putConcurrently() throws Exception {
        final var writers = 8;
        try (var threads = Executors.newFixedThreadPool(writers)) {
            final var puts = IntStream.range(0, writers).<Callable<Long>>mapToObj(w -> () -> index.replace(
                    document("a", "writer " + w), chunks("w" + w, "w" + w, "w" + w))).toList();
            final var versions = threads.invokeAll(puts).stream().map(f -> f.resultNow()).toList();
            assertThat(versions).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
        }
        final var winner = index.find(new DocumentId("a")).orElseThrow().title().replace("writer ", "w");
        assertThat(index.search(vector(1), 50)).extracting(Passage::text).containsExactly(winner, winner, winner);
    }

    @Test
    void should_giveUp_when_anotherWriterHoldsTheDocument() {
        index.replace(document("a", "Old"), chunks("one"));
        transactions.executeWithoutResult(status -> {
            jdbc.sql("select 1 from document where id = 'a' for update").query(Integer.class).single();
            final var put = CompletableFuture.supplyAsync(() -> index.replace(document("a", "New"), chunks("two")));
            assertThat(put).failsWithin(Duration.ofSeconds(8)).withThrowableThat().havingCause()
                    .isInstanceOfAny(QueryTimeoutException.class, TransactionTimedOutException.class);
        });
        assertThat(index.find(new DocumentId("a")).orElseThrow().title()).isEqualTo("Old");
    }

    @Test
    void should_removeChunks_when_documentIsRemoved() {
        index.replace(document("a", "Title"), chunks("one"));
        index.remove(new DocumentId("a"));
        index.remove(new DocumentId("unknown"));
        assertThat(index.find(new DocumentId("a"))).isEmpty();
        assertThat(index.search(vector(1), 50)).isEmpty();
    }

    @Test
    void should_useVectorIndex_when_searching() {
        storeMany();
        final var plan = jdbc.sql("explain " + PostgresPassageIndex.SEARCH)
                .param("question", Arrays.toString(vector(1))).param("limit", 5).query(String.class).list();
        assertThat(String.join("\n", plan)).contains("chunk_embedding_idx");
    }

    @Test
    void should_returnExactOrder_when_searching() {
        storeMany();
        final var question = vector(9_999);
        final var exact = IntStream.range(0, 300).boxed()
                .sorted(Comparator.comparingDouble(i -> -cosine(question, vector(i)))).limit(10)
                .map(i -> "text " + i).toList();

        final var found = index.search(question, 10);

        assertThat(found).extracting(Passage::text).containsExactlyElementsOf(exact);
        final var best = Integer.parseInt(exact.getFirst().substring(5));
        assertThat(found.getFirst().similarity()).isCloseTo(cosine(question, vector(best)),
                offset(1e-4));
        assertThat(found.getFirst().title()).isEqualTo("Title");
        assertThat(found.getFirst().source()).isEqualTo("slack");
    }

    @Test
    void should_return50_when_limitIs50() {
        storeMany();
        assertThat(index.search(vector(1), 50)).hasSize(50);
    }

    private void storeMany() {
        IntStream.range(0, 30).forEach(d -> index.replace(document("doc-" + d, "Title"), IntStream.range(d * 10, d * 10 + 10)
                .mapToObj(i -> new EmbeddedChunk(new Chunk("text " + i), vector(i))).toList()));
    }

    private static Document document(final String id, final String title) {
        return new Document(new DocumentId(id), title, "text", "slack");
    }

    private static List<EmbeddedChunk> chunks(final String... texts) {
        return Arrays.stream(texts).map(t -> new EmbeddedChunk(new Chunk(t), vector(t.hashCode()))).toList();
    }

    private static float[] vector(final long seed) {
        final var random = new Random(seed);
        final var vector = new float[DIMENSIONS];
        IntStream.range(0, DIMENSIONS).forEach(i -> vector[i] = (float) random.nextGaussian());
        return vector;
    }

    private static double cosine(final float[] a, final float[] b) {
        return dot(a, b) / Math.sqrt(dot(a, a) * dot(b, b));
    }

    private static double dot(final float[] a, final float[] b) {
        return IntStream.range(0, a.length).mapToDouble(i -> (double) a[i] * b[i]).sum();
    }
}
