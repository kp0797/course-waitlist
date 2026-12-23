package com.example.waitlist.exception;

import org.springframework.http.HttpStatus;

/** A well-formed request that the enrollment rules refuse. Nothing is changed when this is thrown. */
public class RequestRejectedException extends RuntimeException {

    public enum Reason {
        LEARNER_NOT_FOUND(HttpStatus.NOT_FOUND),
        PREREQUISITE_NOT_MET(HttpStatus.UNPROCESSABLE_CONTENT),
        NOT_ENROLLED(HttpStatus.CONFLICT);

        private final HttpStatus status;

        Reason(HttpStatus status) {
            this.status = status;
        }

        public HttpStatus status() {
            return status;
        }
    }

    private final Reason reason;

    public RequestRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
