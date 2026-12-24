package br.com.tasystorage.dto;

import br.com.tasystorage.exception.Failure;
import java.util.UUID;

public record ErrorResponse(boolean success, UUID requestId, Failure errorCode, String message,
                            long processingTimeMs) {}
