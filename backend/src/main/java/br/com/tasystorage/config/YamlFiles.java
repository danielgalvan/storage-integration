package br.com.tasystorage.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.file.Path;

public final class YamlFiles {
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .setPropertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE);

    private YamlFiles() {}

    public static <T> T read(Path path, Class<T> type) throws IOException {
        return YAML.readValue(path.toFile(), type);
    }
}
