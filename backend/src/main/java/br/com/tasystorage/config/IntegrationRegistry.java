package br.com.tasystorage.config;

import static br.com.tasystorage.exception.Failure.*;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class IntegrationRegistry {
    private final List<Consumer> consumers;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Consumer(String name, boolean enabled, String apiKeyHash) {
        @Override public String toString() { return name; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Registry(List<Consumer> integrations) {}

    public IntegrationRegistry(StorageSettings settings) {
        try {
            Registry registry = YamlFiles.read(settings.integrationsFile(), Registry.class);
            consumers = registry.integrations().stream().filter(Consumer::enabled).toList();
            Set<String> names = new HashSet<>();
            Set<String> hashes = new HashSet<>();
            for (Consumer consumer : consumers) {
                if (consumer.name() == null || !consumer.name().matches("[A-Za-z0-9_-]{1,64}")
                        || !names.add(consumer.name()) || consumer.apiKeyHash() == null
                        || !consumer.apiKeyHash().matches("[0-9a-f]{64}") || !hashes.add(consumer.apiKeyHash())) {
                    throw new IllegalArgumentException();
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Verifique o YAML externo de integrações e chaves.");
        }
    }

    public Consumer authenticate(String key) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{43}")) throw INVALID_API_KEY.error();
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException impossible) {
            throw INTERNAL_ERROR.error();
        }
        Consumer result = null;
        for (Consumer consumer : consumers) {
            if (MessageDigest.isEqual(digest, HexFormat.of().parseHex(consumer.apiKeyHash()))) result = consumer;
        }
        if (result == null) throw INVALID_API_KEY.error();
        return result;
    }
}
