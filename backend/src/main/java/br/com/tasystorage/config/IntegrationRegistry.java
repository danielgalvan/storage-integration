package br.com.tasystorage.config;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.dto.UploadRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class IntegrationRegistry {
    public static final Pattern ATTRIBUTE = Pattern.compile("[a-zA-Z][a-zA-Z0-9_]{0,127}");
    private final List<Consumer> consumers;
    private final Map<Context, Destination> destinations = new HashMap<>();

    public record Consumer(String name, boolean enabled, String apiKeyHash, Set<Integer> allowedViews,
                           Set<Integer> allowedPanels, Set<String> allowedAttributes) {
        @Override public String toString() { return name; }
    }
    public record Destination(int viewCode, Integer panelCode, String attribute, Integer featureCode,
                              boolean standaloneConfirmed, String pathPrefix) {}
    private record Context(int view, Integer panel, String attribute) {}
    private record Registry(List<Consumer> integrations, List<Destination> destinations, List<AttachmentCatalog.Rule> attachments) {}
    private final AttachmentCatalog attachments;

    public AttachmentCatalog attachments() { return attachments; }

    public IntegrationRegistry(StorageSettings settings, OracleMetadata oracle) {
        try {
            Registry registry = YamlFiles.read(settings.integrationsFile(), Registry.class);
            attachments = new AttachmentCatalog(oracle, registry.attachments());
            consumers = registry.integrations().stream().filter(Consumer::enabled).toList();
            Set<String> names = new HashSet<>();
            Set<String> hashes = new HashSet<>();
            for (Consumer c : consumers) {
                if (!c.name.matches("[A-Za-z0-9_-]{1,64}") || !names.add(c.name)
                        || !c.apiKeyHash.matches("[0-9a-f]{64}") || !hashes.add(c.apiKeyHash)
                        || c.allowedViews == null || c.allowedAttributes == null) {
                    throw new IllegalArgumentException();
                }
            }
            for (Destination d : registry.destinations()) {
                if (d.viewCode <= 0 || (d.panelCode != null && d.panelCode <= 0)
                        || !ATTRIBUTE.matcher(d.attribute).matches() || (d.featureCode != null && d.featureCode <= 0)
                        || (d.standaloneConfirmed && (!d.pathPrefix.matches("tasy-storage://[A-Za-z0-9.-]+/([A-Za-z0-9._~-]+/)*")
                            || d.pathPrefix.contains("/../")))
                        || destinations.put(new Context(d.viewCode, d.panelCode, d.attribute), d) != null) {
                    throw new IllegalArgumentException();
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Verifique o YAML externo de integrações, chaves e destinos.");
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
            if (MessageDigest.isEqual(digest, HexFormat.of().parseHex(consumer.apiKeyHash))) result = consumer;
        }
        if (result == null) throw INVALID_API_KEY.error();
        return result;
    }

    public Destination authorize(Consumer c, UploadRequest r) {
        if (r.viewCode() == null || r.viewCode() <= 0 || (r.panelCode() != null && r.panelCode() <= 0)
                || r.attribute() == null || !ATTRIBUTE.matcher(r.attribute()).matches()) {
            throw INVALID_STORAGE_CONTEXT.error();
        }
        boolean panelAllowed = r.panelCode() == null
                ? c.allowedPanels == null || c.allowedPanels.isEmpty()
                : c.allowedPanels != null && c.allowedPanels.contains(r.panelCode());
        if (!c.allowedViews.contains(r.viewCode()) || !c.allowedAttributes.contains(r.attribute()) || !panelAllowed) {
            throw ACCESS_DENIED.error();
        }
        Destination destination = destinations.get(new Context(r.viewCode(), r.panelCode(), r.attribute()));
        if (destination == null) throw INVALID_STORAGE_CONTEXT.error();
        return destination;
    }
}
