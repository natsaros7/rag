package org.poc.rag.ask.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;
import org.poc.rag.ask.application.ModelSlot.Ticket;

class ModelSlotTest {

    @Test
    void should_refuse_when_queueIsFull() {
        final var slot = new ModelSlot(3);
        final var tickets = List.of(enter(slot), enter(slot), enter(slot), enter(slot));
        assertThat(slot.tryEnter()).isEmpty();
        tickets.get(2).close();
        assertThat(slot.tryEnter()).as("a place is free after one left").isPresent();
        assertThat(slot.tryEnter()).isEmpty();
    }

    @Test
    void should_wakeNext_when_slotIsGivenBack() throws InterruptedException {
        final var slot = new ModelSlot(3);
        final var first = enter(slot);
        final var second = enter(slot);
        assertThat(first.await()).isTrue();
        final var waiting = CompletableFuture.supplyAsync(() -> await(second));
        assertThat(waiting).isNotDone();
        first.close();
        assertThat(waiting).succeedsWithin(Duration.ofSeconds(2)).isEqualTo(true);
    }

    @Test
    void should_stopWaiting_when_ticketIsClosedByAnotherThread() {
        final var slot = new ModelSlot(3);
        final var first = enter(slot);
        final var second = enter(slot);
        final var waiting = CompletableFuture.supplyAsync(() -> await(second));
        second.close();
        assertThat(waiting).succeedsWithin(Duration.ofSeconds(2)).isEqualTo(false);
        first.close();
        assertThat(enter(slot).holdsSlot()).isTrue();
    }

    @Test
    void should_giveBackOnce_when_closedTwice() {
        final var slot = new ModelSlot(3);
        final var first = enter(slot);
        final var second = enter(slot);
        final var third = enter(slot);
        first.close();
        first.close();
        assertThat(second.holdsSlot()).isTrue();
        assertThat(third.holdsSlot()).isFalse();
    }

    /** 0 enters; any other number closes one of the open tickets, whether it runs or waits. */
    @Property
    void should_serveInOrderAndGiveBack_when_ticketsEndInAnyOrder(
            @ForAll final List<@IntRange(max = 6) Integer> steps, @ForAll @IntRange(max = 4) final int queue) {
        final var slot = new ModelSlot(queue);
        final var open = new ArrayList<Ticket>();
        for (final var step : steps) {
            if (step == 0) {
                final var hasRoom = open.size() <= queue;
                final var ticket = slot.tryEnter();
                assertThat(ticket.isPresent()).isEqualTo(hasRoom);
                ticket.ifPresent(open::add);
            } else if (!open.isEmpty()) {
                open.remove(step % open.size()).close();
            }
            for (var i = 0; i < open.size(); i++) {
                assertThat(open.get(i).holdsSlot()).as("only the oldest open ticket holds the slot").isEqualTo(i == 0);
            }
        }
        open.forEach(Ticket::close);
        assertThat(enter(slot).holdsSlot()).isTrue();
    }

    private static Ticket enter(final ModelSlot slot) {
        return slot.tryEnter().orElseThrow();
    }

    private static boolean await(final Ticket ticket) {
        try {
            return ticket.await();
        } catch (final InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
