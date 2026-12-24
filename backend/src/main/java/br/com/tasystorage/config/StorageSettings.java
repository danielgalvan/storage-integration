package br.com.tasystorage.config;

import jakarta.validation.constraints.*;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("storage")
@Validated
public record StorageSettings(@NotNull Path integrationsFile, @Min(1) @Max(268435456) int maxFileBytes,
                              @Min(1) @Max(64) int concurrentUploads,
                              List<@Pattern(regexp = "https?://[a-zA-Z0-9.:-]+") String> origins) {
    // Base64, quebras de linha escapadas em JSON e margem para os metadados.
    public int maxRequestBytes() {
        return maxFileBytes * 3 / 2 + 8192;
    }
}
