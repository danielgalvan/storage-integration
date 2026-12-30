package br.com.tasystorage.controller;

import br.com.tasystorage.dto.ErrorResponse;
import br.com.tasystorage.exception.ApiException;
import br.com.tasystorage.exception.Failure;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class Trace {
    public final UUID id = UUID.randomUUID();
    private final long start = System.nanoTime();
    public String consumer, attribute, mime;
    public Integer panel, view, size;
    public Failure failure;

    public static Trace of(HttpServletRequest request) {
        return (Trace) request.getAttribute(Trace.class.getName());
    }

    public long elapsed() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    public ErrorResponse error(Failure code) {
        failure = code;
        return new ErrorResponse(false, id, code, code.message, elapsed());
    }

    public ErrorResponse error(ApiException exception) {
        failure = exception.failure;
        return new ErrorResponse(false, id, exception.failure, exception.getMessage(), elapsed());
    }
}
