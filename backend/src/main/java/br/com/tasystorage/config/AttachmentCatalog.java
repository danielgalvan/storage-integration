package br.com.tasystorage.config;

import static br.com.tasystorage.exception.Failure.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public final class AttachmentCatalog {
    public record Column(String name, String type, int length, String required, String fk) {
        public Object value(JsonNode node) {
            if (node == null || node.isNull()) throw INVALID_ATTACHMENT_FIELDS.error();
            if ("NUMBER".equals(type)) {
                String n = node.asText();
                if ((!node.isIntegralNumber() && !node.isTextual()) || !n.matches("[0-9]{1,18}")) {
                    throw INVALID_ATTACHMENT_FIELDS.error();
                }
                long id = Long.parseLong(n);
                if (id <= 0) throw INVALID_ATTACHMENT_FIELDS.error();
                return id;
            }
            String value = node.textValue();
            if (value == null || value.isBlank() || !value.equals(value.strip())
                    || value.codePointCount(0, value.length()) > length
                    || value.chars().anyMatch(Character::isISOControl)) throw INVALID_ATTACHMENT_FIELDS.error();
            return value;
        }
    }

    public record Entry(int viewCode, int panelCode, String attribute, int featureCode, String route,
                        int criteriaCode, String tableName, String storageName, int maxPath, List<Column> columns) {
        public boolean hasStorage() {
            return storageName != null && !storageName.equalsIgnoreCase("TEMP")
                    && storageName.matches("[A-Z][A-Z0-9_]{0,127}");
        }
    }

    public record Target(Entry entry, Column fk, Map<String, Column> fields, int activeFeatureCode) {
        public Map<String, Object> values(JsonNode parent, Map<String, JsonNode> supplied) {
            if (supplied == null) supplied = Map.of();
            if (!fields.keySet().containsAll(supplied.keySet()) || supplied.containsKey(fk.name())) {
                throw INVALID_ATTACHMENT_FIELDS.error();
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put(fk.name(), fk.value(parent));
            for (Column col : fields.values()) {
                if ("S".equals(col.required()) || supplied.containsKey(col.name())) {
                    result.put(col.name(), col.value(supplied.get(col.name())));
                }
            }
            return result;
        }
    }

    public record Lookup(Entry entry, List<Integer> panels, List<Column> fkCandidates,
                         Column fk, List<Column> extras, boolean canPersist) {}

    private final OracleMetadata oracle;

    public AttachmentCatalog(OracleMetadata oracle) {
        this.oracle = oracle;
    }

    public Lookup lookup(Integer view, String attribute) {
        List<Entry> entries = find(view, attribute);
        Entry entry = entries.getFirst();
        List<Integer> panels = entries.stream().map(Entry::panelCode).filter(id -> id > 0)
                .distinct().sorted().toList();
        List<Column> fks = foreignKeys(entry);
        Column fk = fks.size() == 1 ? fks.getFirst() : null;
        List<Column> extras = entry.columns().stream()
                .filter(col -> "S".equals(col.required()) || "S".equals(col.fk()))
                .filter(col -> fk == null || !col.name().equals(fk.name())).toList();
        boolean canPersist = entry.hasStorage() && !fks.isEmpty();
        return new Lookup(entry, panels, fks, fk, extras, canPersist);
    }

    public Entry resolveForUpload(Integer view, String attribute, Integer panelCode) {
        return select(find(view, attribute), panelCode);
    }

    public Target resolveForWrite(Integer view, String attribute, Integer panelCode, String fkAttribute,
                                  Integer activeFeatureCode) {
        return resolveTarget(select(find(view, attribute), panelCode), fkAttribute, activeFeatureCode);
    }

    public List<Target> resolveForWriteCandidates(Integer view, String attribute, Integer panelCode,
                                                   String fkAttribute, Integer activeFeatureCode) {
        List<Entry> entries = find(view, attribute);
        if (panelCode != null) {
            entries = entries.stream().filter(candidate -> candidate.panelCode() == panelCode).toList();
            if (entries.size() != 1) throw INVALID_STORAGE_CONTEXT.error();
        }
        return entries.stream().map(entry -> resolveTarget(entry, fkAttribute, activeFeatureCode)).toList();
    }

    private Target resolveTarget(Entry entry, String fkAttribute, Integer activeFeatureCode) {
        validate(entry);
        List<Column> candidates = foreignKeys(entry);
        String requested = fkAttribute == null || fkAttribute.isBlank()
                ? null : fkAttribute.trim().toUpperCase(Locale.ROOT);
        List<Column> matches = requested == null
                ? candidates : candidates.stream().filter(col -> col.name().equals(requested)).toList();
        if (matches.size() != 1) throw INVALID_ATTACHMENT_FIELDS.error();
        Column fk = matches.getFirst();
        Map<String, Column> fields = new TreeMap<>();
        for (Column col : entry.columns()) {
            if (!col.name().equals(fk.name())) fields.put(col.name(), col);
        }
        int active = activeFeatureCode == null ? entry.featureCode() : activeFeatureCode;
        if (active <= 0) throw INVALID_STORAGE_CONTEXT.error();
        return new Target(entry, fk, Collections.unmodifiableMap(fields), active);
    }

    private List<Entry> find(Integer view, String attribute) {
        String normalized = attribute == null ? null : attribute.trim().toUpperCase(Locale.ROOT);
        if (view == null || view <= 0 || !identifier(normalized)) throw INVALID_STORAGE_CONTEXT.error();
        List<Entry> entries = oracle.find(view, normalized);
        if (entries.isEmpty()) throw STORAGE_ATTRIBUTE_NOT_FOUND.error();
        Entry first = entries.getFirst();
        if (entries.stream().anyMatch(entry -> !Objects.equals(entry.tableName(), first.tableName())
                || !Objects.equals(entry.storageName(), first.storageName()))) {
            throw INVALID_STORAGE_CONTEXT.error();
        }
        return entries;
    }

    private static Entry select(List<Entry> entries, Integer panelCode) {
        Entry entry;
        if (panelCode == null) {
            entry = entries.getFirst();
        } else {
            List<Entry> matches = entries.stream()
                    .filter(candidate -> candidate.panelCode() == panelCode).toList();
            if (matches.size() != 1) throw INVALID_STORAGE_CONTEXT.error();
            entry = matches.getFirst();
        }
        validate(entry);
        return entry;
    }

    private static void validate(Entry entry) {
        if (!entry.hasStorage()) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        if (entry.viewCode() <= 0 || entry.panelCode() <= 0 || entry.featureCode() <= 0
                || entry.criteriaCode() <= 0 || entry.route() == null
                || !entry.route().matches("[a-zA-Z0-9_-]{1,80}") || !identifier(entry.tableName())
                || !identifier(entry.attribute()) || entry.maxPath() <= 0) {
            throw INVALID_STORAGE_CONTEXT.error();
        }
        Set<String> names = new HashSet<>();
        for (Column col : entry.columns()) {
            if (!identifier(col.name()) || col.name().equals(entry.attribute()) || col.name().equals("NR_SEQUENCIA")
                    || !List.of("NUMBER", "VARCHAR2", "CHAR").contains(col.type())
                    || (!col.type().equals("NUMBER") && (col.length() < 1 || col.length() > 4000))
                    || !names.add(col.name())) throw INVALID_STORAGE_CONTEXT.error();
        }
    }

    private static List<Column> foreignKeys(Entry entry) {
        return entry.columns().stream().filter(col -> "S".equals(col.fk())).toList();
    }

    private static boolean identifier(String value) {
        return value != null && value.matches("[A-Z][A-Z0-9_]{0,127}");
    }
}
