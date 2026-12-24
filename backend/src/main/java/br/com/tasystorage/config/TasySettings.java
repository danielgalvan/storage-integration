package br.com.tasystorage.config;

import jakarta.validation.constraints.*;
import java.net.URI;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("tasy")
@Validated
public record TasySettings(@NotNull URI baseUrl, @NotNull Path credentialsFile, @Min(1) int timeoutSeconds,
                           String computerName, String osUsername, String ipMachine, String scope, String timezone,
                           @Pattern(regexp = "[0-9]*") String refreshActiveFeatureCode,
                           @Pattern(regexp = "[0-9]*") String refreshFeatureCode,
                           @Pattern(regexp = "[A-Za-z0-9_-]*") String refreshFeatureRoute,
                           @Min(1) int fallbackTtlSeconds) {
    @AssertTrue
    public boolean isSafeUrl() {
        return baseUrl != null && baseUrl.getHost() != null && baseUrl.getUserInfo() == null
                && baseUrl.getQuery() == null && baseUrl.getFragment() == null
                && ("https".equals(baseUrl.getScheme()) || ("http".equals(baseUrl.getScheme())
                    && ("127.0.0.1".equals(baseUrl.getHost()) || "localhost".equals(baseUrl.getHost()))));
    }
}
