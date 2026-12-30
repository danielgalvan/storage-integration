package br.com.tasystorage.exception;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.controller.Trace;
import br.com.tasystorage.dto.ErrorResponse;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handle(Exception e, HttpServletRequest request) {
        Failure failure = switch (e) {
            case ApiException ex -> ex.failure;
            case HttpMessageNotReadableException ex -> ex.getMostSpecificCause() instanceof StreamConstraintsException
                    ? FILE_TOO_LARGE : INVALID_REQUEST;
            case MethodArgumentNotValidException ignored -> INVALID_REQUEST;
            case HttpMediaTypeNotSupportedException ignored -> INVALID_CONTENT_TYPE;
            default -> INTERNAL_ERROR;
        };
        Trace trace = Trace.of(request);
        ErrorResponse response = e instanceof ApiException apiException
                ? trace.error(apiException) : trace.error(failure);
        return ResponseEntity.status(failure.status).body(response);
    }
}
