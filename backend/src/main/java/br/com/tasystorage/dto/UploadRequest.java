package br.com.tasystorage.dto;

import jakarta.validation.constraints.NotNull;

public record UploadRequest(Integer panelCode, Integer viewCode, String attribute,
                            @NotNull String fileName, @NotNull String contentType, @NotNull String base64) {
    @Override
    public String toString() {
        return "UploadRequest[redacted]";
    }
}
