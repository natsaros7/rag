package org.poc.rag.ask.adapter.in.web;

import org.poc.rag.ask.application.QueueFullException;
import org.poc.rag.ask.application.TextNotEmbeddableException;
import org.poc.rag.ask.application.port.out.EmbedderUnavailableException;
import org.poc.rag.ask.application.port.out.ModelUnavailableException;
import org.poc.rag.ask.application.port.out.PromptTooLongException;
import org.poc.rag.ask.application.port.out.TextTooLongException;
import org.poc.rag.ask.domain.DocumentTooLargeException;
import org.poc.rag.ask.domain.InvalidInputException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedRuntimeException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ProblemHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ProblemHandler.class);
    /** About one answer. */
    private static final String RETRY_AFTER_SECONDS = "15";

    @ExceptionHandler
    ProblemDetail invalid(final InvalidInputException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail tooLarge(final DocumentTooLargeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, e.getMessage());
    }

    /** Only a question gets here: a document's chunks are halved instead. */
    @ExceptionHandler
    ProblemDetail questionTooLong(final TextTooLongException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "question is too long for the embedding model");
    }

    @ExceptionHandler
    ProblemDetail notEmbeddable(final TextNotEmbeddableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail unavailable(final EmbedderUnavailableException e) {
        // only the type of the cause: its message can quote the embedder's answer, and that can quote the text
        LOG.warn("{} ({})", e.getMessage(), e.getCause() == null ? "no cause" : e.getCause().getClass().getSimpleName());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "the embedding model is not available, try again later");
    }

    @ExceptionHandler
    ProblemDetail modelUnavailable(final ModelUnavailableException e) {
        LOG.warn("{} ({})", e.getMessage(), e.getCause() == null ? "no cause" : e.getCause().getClass().getSimpleName());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "the language model is not available, try again later");
    }

    @ExceptionHandler
    ProblemDetail promptTooLong(final PromptTooLongException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> queueFull(final QueueFullException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage()));
    }

    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class,
            CannotCreateTransactionException.class, TransactionTimedOutException.class})
    ProblemDetail databaseUnavailable(final NestedRuntimeException e) {
        // the message says whether the pool is full or the connection refused; it holds no values, see logServerErrorDetail
        LOG.warn("the database did not answer ({}: {})", e.getClass().getSimpleName(), e.getMostSpecificCause().getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "the database is not available, try again later");
    }
}
