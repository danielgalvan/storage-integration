package br.com.tasystorage.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

public record AttachmentRequest(@NotNull Integer viewCode, @NotNull String attribute, Integer panelCode,
                                String fkAttribute, Integer activeFeatureCode, @NotNull JsonNode fk,
                                Map<String, JsonNode> additionalFields,
                                @NotNull String fileName,
                                @NotNull String contentType, @NotNull String base64) {
    public UploadRequest file(int panel) {
        return new UploadRequest(panel, viewCode, attribute, fileName, contentType, base64);
    }

    @Override public String toString() { return "AttachmentRequest[redacted]"; }
}
