package br.com.tasystorage.dto;

import java.util.UUID;

public record UploadResponse(boolean success, UUID requestId, String storagePath, String fileName,
                             String contentType, int size, long processingTimeMs) {}
