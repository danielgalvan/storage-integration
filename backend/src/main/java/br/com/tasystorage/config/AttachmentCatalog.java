package br.com.tasystorage.config;

import static br.com.tasystorage.exception.Failure.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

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

    // O Oracle fornece os metadados. As regras externas controlam a escrita.
    public record Rule(int viewCode, String attribute, String fkAttribute, Set<String> additionalFields,
                       Set<String> writers, Integer activeFeatureCode, Integer panelCode) {}
    private record Key(int view, String attribute) {}
    public record Target(Entry entry, Rule rule, Column fk, Map<String, Column> extras) {
        public boolean canWrite(IntegrationRegistry.Consumer c) {
            return rule.writers != null && rule.writers.contains(c.name()) && entry.hasStorage();
        }

        public Map<String, Object> values(JsonNode parent, Map<String, JsonNode> supplied) {
            if (supplied == null) supplied = Map.of();
            if (!extras.keySet().containsAll(supplied.keySet())) throw INVALID_ATTACHMENT_FIELDS.error();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put(fk.name(), fk.value(parent));
            for (Column col : extras.values()) {
                if ("S".equals(col.required()) || supplied.containsKey(col.name())) {
                    result.put(col.name(), col.value(supplied.get(col.name())));
                }
            }
            return result;
        }
    }

    private final Map<Key, Rule> rules = new HashMap<>();
    private final OracleMetadata oracle;

    public AttachmentCatalog(OracleMetadata oracle, List<Rule> permissions) {
        this.oracle = oracle;
        if (permissions == null) return;
        for (Rule r : permissions) {
            if (r.viewCode <= 0 || !identifier(r.attribute)
                    || rules.put(new Key(r.viewCode, r.attribute), r) != null) {
                throw new IllegalArgumentException("Revise as permissões de anexo por visão e atributo.");
            }
        }
    }

    public Target resolve(IntegrationRegistry.Consumer c, Integer view, String attribute, boolean write) {
        if (view == null || view <= 0 || !identifier(attribute)) throw INVALID_STORAGE_CONTEXT.error();
        if (!c.allowedViews().contains(view) || !c.allowedAttributes().contains(attribute)) throw ACCESS_DENIED.error();
        Rule r = rules.getOrDefault(new Key(view, attribute), new Rule(view, attribute, null, Set.of(), Set.of(), null, null));
        if (write && (r.writers == null || !r.writers.contains(c.name()))) throw ACCESS_DENIED.error();
        List<Entry> matches = oracle.find(view, attribute).stream()
                .filter(e -> r.panelCode == null || r.panelCode == e.panelCode).toList();
        if (!matches.isEmpty() && (c.allowedPanels() == null
                || matches.stream().noneMatch(e -> c.allowedPanels().contains(e.panelCode)))) throw ACCESS_DENIED.error();
        matches = matches.stream().filter(e -> c.allowedPanels().contains(e.panelCode)).toList();
        if (matches.size() != 1) throw INVALID_STORAGE_CONTEXT.error();
        Entry e = matches.getFirst();
        if (write && !e.hasStorage()) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        if (e.viewCode <= 0 || e.panelCode <= 0 || e.featureCode <= 0 || e.criteriaCode <= 0
                || e.route == null || !e.route.matches("[a-zA-Z0-9_-]{1,80}") || !identifier(e.tableName) || !identifier(e.attribute)
                || e.maxPath <= 0 || r.activeFeatureCode != null && r.activeFeatureCode <= 0) {
            throw INVALID_STORAGE_CONTEXT.error();
        }
        Map<String, Column> columns = new HashMap<>();
        for (Column col : e.columns) {
            if (!identifier(col.name) || col.name.equals(e.attribute) || col.name.equals("NR_SEQUENCIA")
                    || !List.of("NUMBER","VARCHAR2","CHAR").contains(col.type)
                    || (!col.type.equals("NUMBER") && (col.length < 1 || col.length > 4000))
                    || columns.put(col.name, col) != null) throw INVALID_STORAGE_CONTEXT.error();
        }
        List<Column> candidates = e.columns.stream().filter(col -> "S".equals(col.fk)
                && (r.fkAttribute == null || col.name.equals(r.fkAttribute))).toList();
        if (candidates.size() != 1) throw INVALID_ATTACHMENT_FIELDS.error();
        Column fk = candidates.getFirst();
        Map<String, Column> extras = new TreeMap<>();
        if (r.additionalFields != null) {
            for (String name : r.additionalFields) {
                if (!columns.containsKey(name) || name.equals(fk.name)) throw INVALID_STORAGE_CONTEXT.error();
                extras.put(name, columns.get(name));
            }
        }
        for (Column col : candidatesForView(e)) {
            if (!col.name.equals(fk.name) && !extras.containsKey(col.name)) throw INVALID_STORAGE_CONTEXT.error();
        }
        return new Target(e, r, fk, Collections.unmodifiableMap(extras));
    }

    private static List<Column> candidatesForView(Entry e) {
        return e.columns.stream().filter(c -> "S".equals(c.fk) && "S".equals(c.required)).toList();
    }

    private static boolean identifier(String s) {
        return s != null && s.matches("[A-Z][A-Z0-9_]{0,127}");
    }

}
