package org.poc.rag.ask.application;

public class QueueFullException extends RuntimeException {

    QueueFullException() {
        super("too many questions are waiting, try again later");
    }
}
