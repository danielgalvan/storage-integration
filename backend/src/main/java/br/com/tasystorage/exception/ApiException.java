package br.com.tasystorage.exception;

public final class ApiException extends RuntimeException {
    public final Failure failure;

    ApiException(Failure failure) {
        super(failure.message);
        this.failure = failure;
    }
}
