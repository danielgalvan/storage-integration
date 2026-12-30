package br.com.tasystorage.exception;

public final class ApiException extends RuntimeException {
    public final Failure failure;

    ApiException(Failure failure) {
        this(failure, failure.message);
    }

    ApiException(Failure failure, String message) {
        super(message);
        this.failure = failure;
    }
}
