package org.poc.rag.ask.application;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;

/** Lets one question at a time use the model. The others wait in order, and at most {@code maxWaiting} of them. */
public class ModelSlot {

    private final int maxWaiting;
    private final Queue<Ticket> waiting = new ArrayDeque<>();
    private Ticket holder;

    public ModelSlot(final int maxWaiting) {
        this.maxWaiting = maxWaiting;
    }

    /** Never blocks. Empty when the queue is full. The caller has to close the ticket, also when it never got the slot. */
    public synchronized Optional<Ticket> tryEnter() {
        if (holder != null && waiting.size() >= maxWaiting) {
            return Optional.empty();
        }
        final var ticket = new Ticket();
        if (holder == null) {
            grant(ticket);
        } else {
            waiting.add(ticket);
        }
        return Optional.of(ticket);
    }

    private void grant(final Ticket ticket) {
        holder = ticket;
        if (ticket != null) {
            ticket.settled.countDown();
        }
    }

    private synchronized boolean isHolder(final Ticket ticket) {
        return holder == ticket;
    }

    private synchronized void leave(final Ticket ticket) {
        if (holder == ticket) {
            grant(waiting.poll());
        } else {
            waiting.remove(ticket);
        }
        ticket.settled.countDown();
    }

    public final class Ticket implements AutoCloseable {

        private final CountDownLatch settled = new CountDownLatch(1);

        private Ticket() {
        }

        public boolean holdsSlot() {
            return isHolder(this);
        }

        /** Waits for the slot. False when the ticket was closed in the meantime, for example because the client left. */
        public boolean await() throws InterruptedException {
            settled.await();
            return holdsSlot();
        }

        @Override
        public void close() {
            leave(this);
        }
    }
}
