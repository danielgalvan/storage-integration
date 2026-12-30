package br.com.tasystorage.tasy.storage;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.AttachmentCatalog.*;
import br.com.tasystorage.config.OracleMetadata;
import br.com.tasystorage.dto.AttachmentRequest;
import br.com.tasystorage.exception.*;
import br.com.tasystorage.tasy.TasyHttp;
import br.com.tasystorage.tasy.session.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PanelClient {
    private static final Logger LOG = LoggerFactory.getLogger(PanelClient.class);
    private final SessionManager sessions;
    private final TasyHttp http;
    private final StorageClient files;
    private final ObjectMapper mapper;
    private final OracleMetadata oracle;

    public PanelClient(SessionManager sessions, TasyHttp http, StorageClient files, ObjectMapper mapper, OracleMetadata oracle) {
        this.sessions = sessions;
        this.http = http;
        this.files = files;
        this.mapper = mapper;
        this.oracle = oracle;
    }

    public record Saved(long sequence, String path, int panelCode) {
        @Override public String toString() { return "Saved[redacted]"; }
    }

    private record Prepared(Target target, ObjectNode merged, ObjectNode lookupParams, ObjectNode original,
                            ObjectNode current, Object parent, long sequence) {}

    public Saved insert(List<Target> targets, AttachmentRequest input, Map<String, Object> values, byte[] bytes) {
        if (targets.isEmpty()) throw TASY_NEW_RECORD_FAILED.error();
        TasySession session = sessions.acquire();
        Prepared prepared = null;
        ApiException preparationFailure = null;
        for (Target candidate : targets) {
            try {
                prepared = prepare(session, candidate, values);
                break;
            } catch (ApiException ex) {
                if (ex.failure != TASY_NEW_RECORD_FAILED && ex.failure != TASY_VALIDATION_FAILED) throw ex;
                preparationFailure = ex;
            }
        }
        if (prepared == null) throw preparationFailure == null ? TASY_NEW_RECORD_FAILED.error() : preparationFailure;

        Target target = prepared.target();
        Entry e = target.entry();
        String key = target.fk().name();
        Object parent = prepared.parent();
        ObjectNode merged = prepared.merged();
        ObjectNode current = prepared.current();
        long id = prepared.sequence();

        byte[] uploaded = files.sendFile(session, e.featureCode(), input.file(e.panelCode()), bytes);
        String temporary = files.confirmedPath(uploaded, "tasy-storage://", true);
        if (temporary.length() > e.maxPath()) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        current.put(e.attribute(), temporary);
        var insert = base(e, "INSERT");
        insert.set("paramsByName", merged);
        insert.set("registro", current);
        insert.set("registroOld", prepared.original().deepCopy().put("_NEW_RECORD", true));
        insert.putObject("attachedFile").putObject(e.attribute()).put("attribute", e.attribute())
                .put("file", temporary).put("saveOnBase", false).put("stored", temporary);

        // A partir daqui uma falha pode ocorrer depois da inclusão. Nunca repetir ou excluir o anexo.
        String phase = "persist";
        try {
            post(session, target, "persist", insert, TASY_PERSIST_UNCONFIRMED);
            phase = "datasource";
            var query = mapper.createObjectNode().putNull("actionName").putNull("legendDefinition")
                    .put("pageBegin", 1).put("recordsPerPage", 500).put("saveOrderBy", false).put("tipoAtivacao", 3);
            query.putObject("filterValues");
            query.putObject("functionVariables");
            ObjectNode lookup = prepared.lookupParams().deepCopy();
            lookup.remove("cdSetorAtendimento");
            query.set("parameters", lookup);
            JsonNode rows = post(session, target, "datasource", query, TASY_PERSIST_UNCONFIRMED);
            JsonNode row = find(rows, key, parent, id, 0);
            if (row == null) {
                LOG.warn("Tasy persist confirmation found no row: view={} panel={} table={}",
                        e.viewCode(), e.panelCode(), e.tableName());
                throw TASY_PERSIST_UNCONFIRMED.error();
            }
            String path = unwrap(row.path(e.attribute())).textValue();
            if (path == null || path.equals(temporary) || path.length() > e.maxPath()) {
                LOG.warn("Tasy persist confirmation returned no definitive file path: view={} panel={} table={}",
                        e.viewCode(), e.panelCode(), e.tableName());
                throw TASY_PERSIST_UNCONFIRMED.error();
            }
            StorageClient.validateUri(path, "tasy-storage://" + e.storageName() + ".", false);
            return new Saved(id, path, e.panelCode());
        } catch (ApiException ex) {
            if (ex.failure == TASY_VALIDATION_FAILED) throw ex;
            Saved confirmed = confirmCommitted(target, parent, id, temporary);
            if (confirmed != null) return confirmed;
            LOG.warn("Tasy persist flow failed at {}: view={} panel={} table={} error={}",
                    phase, e.viewCode(), e.panelCode(), e.tableName(), ex.failure);
            if (ex.failure == TASY_PERSIST_UNCONFIRMED) throw ex;
            throw TASY_PERSIST_UNCONFIRMED.error();
        } catch (IllegalArgumentException ex) {
            Saved confirmed = confirmCommitted(target, parent, id, temporary);
            if (confirmed != null) return confirmed;
            LOG.warn("Tasy persist flow failed at {}: view={} panel={} table={} error={}",
                    phase, e.viewCode(), e.panelCode(), e.tableName(), ex.getClass().getSimpleName());
            throw TASY_PERSIST_UNCONFIRMED.error();
        }
    }

    private Saved confirmCommitted(Target target, Object parent, long sequence, String temporary) {
        Entry entry = target.entry();
        try {
            String path = oracle.persistedPath(entry, target.fk().name(), parent, sequence);
            if (path == null || path.equals(temporary) || path.length() > entry.maxPath()) return null;
            StorageClient.validateUri(path, "tasy-storage://" + entry.storageName() + ".", false);
            LOG.info("Tasy persistence confirmed through Oracle: view={} panel={} table={}",
                    entry.viewCode(), entry.panelCode(), entry.tableName());
            return new Saved(sequence, path, entry.panelCode());
        } catch (ApiException | IllegalArgumentException ex) {
            LOG.warn("Oracle could not confirm Tasy persistence: view={} panel={}", entry.viewCode(), entry.panelCode());
            return null;
        }
    }

    private Prepared prepare(TasySession session, Target target, Map<String, Object> values) {
        Entry e = target.entry();
        String key = target.fk().name();
        Object parent = values.get(key);
        var lookupParams = mapper.createObjectNode().put("_schematicObjCode", e.panelCode())
                .put("isToReloadActivationParameters", true).put("cdSetorAtendimento", 0);
        lookupParams.set(key, mapper.valueToTree(parent));
        var prepare = base(e, "NEW_RECORD");
        prepare.set("paramsByName", lookupParams.deepCopy());
        JsonNode data = post(session, target, "new-record", prepare, TASY_NEW_RECORD_FAILED).path("dados");
        if (!(data.path("registro") instanceof ObjectNode record)) {
            throw TASY_NEW_RECORD_FAILED.error("O Tasy não retornou o registro preparado para a tabela "
                    + e.tableName() + " no painel " + e.panelCode() + ".");
        }
        if (!matches(record.path(key), parent)) {
            throw TASY_NEW_RECORD_FAILED.error("O registro preparado pelo Tasy não confirmou a FK " + key
                    + " na tabela " + e.tableName() + " pelo painel " + e.panelCode() + ".");
        }
        JsonNode seq = unwrap(record.path("NR_SEQUENCIA"));
        if (!seq.asText().matches("[1-9][0-9]{0,17}")) {
            throw TASY_NEW_RECORD_FAILED.error("O Tasy não devolveu NR_SEQUENCIA para a tabela "
                    + e.tableName() + " no painel " + e.panelCode() + ".");
        }
        long id = Long.parseLong(seq.asText());
        ObjectNode merged = mapper.createObjectNode();
        if (data.path("paramsByName") instanceof ObjectNode returned) merged.setAll(returned);
        merged.setAll(lookupParams);
        ObjectNode current = record.deepCopy();
        values.forEach((k,v) -> current.set(k, mapper.valueToTree(v)));
        return new Prepared(target, merged, lookupParams, record.deepCopy(), current, parent, id);
    }

    private ObjectNode base(Entry e, String action) {
        ObjectNode payload = mapper.createObjectNode().put("acao", action).put("tableName", e.tableName());
        payload.putObject("functionVariables");
        payload.putObject("lookupActivatorParameters");
        return payload;
    }

    private JsonNode post(TasySession s, Target t, String action, ObjectNode body, Failure failure) {
        Entry e = t.entry();
        String path = "/resources/schematic/" + e.route() + "/dbpanels/" + e.panelCode() + "/" + action
                + (action.equals("datasource") ? "?criteria-code=" + e.criteriaCode() + "&" : "?")
                + "view-code=" + e.viewCode();
        int active = t.activeFeatureCode();
        var request = http.withOrigin(path).header("Authorization", "BEARER " + s.access())
                .header("Content-Type", "application/json;charset=UTF-8")
                .header("active-feature-code", Integer.toString(active)).header("feature-code", Integer.toString(e.featureCode()))
                .header("feature-route", e.route()).header("locale-customization", "all")
                .header("tasybackendversion", "dev");
        if (!s.cookies().isEmpty()) request.header("Cookie", TasySession.cookieHeader(s.cookies()));
        try {
            var response = http.send(request.POST(BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body))).build(), failure);
            if (response.statusCode() == 401) {
                sessions.unauthorized(s);
                throw TASY_AUTHENTICATION_FAILED.error();
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw responseFailure(response.statusCode(), response.body(), action, failure, e);
            }
            if (action.equals("persist") && response.body().length == 0) return mapper.createObjectNode();
            JsonNode result = mapper.readTree(response.body());
            if (result == null || result.isNull() || result.isMissingNode() || !result.path("success").asBoolean(true)
                    || result.hasNonNull("error") || result.hasNonNull("erro")) {
                throw responseFailure(response.statusCode(), response.body(), action, failure, e);
            }
            return result;
        } catch (IOException ex) {
            throw failure.error();
        }
    }

    private ApiException responseFailure(int status, byte[] body, String action, Failure fallback, Entry entry) {
        JsonNode error = null;
        if (action.equals("persist") || action.equals("new-record")) {
            try {
                JsonNode root = mapper.readTree(body);
                error = root.path("error");
            } catch (IOException ignored) {
                // Resposta não JSON: preservar a falha genérica de persistência.
            }
        }
        if (error != null && error.isObject()) {
            int tipoErro = error.path("tipoErro").asInt(-1);
            String message = diagnosticMessage(error);
            if (tipoErro == 5 && message != null) {
                return TASY_VALIDATION_FAILED.error(validationMessage(message, entry));
            }
            LOG.warn("Tasy action rejected request: action={} status={} tipoErro={} message={}",
                    action, status, tipoErro, message == null ? "[indisponível]" : message);
            if (message != null) {
                return fallback.error("Retorno do Tasy (HTTP " + status + ", tipoErro " + tipoErro
                        + "): " + message);
            }
        } else {
            LOG.warn("Tasy action rejected request: action={} status={} responseFormat=unrecognized",
                    action, status);
        }
        return fallback.error();
    }

    private static String diagnosticMessage(JsonNode error) {
        String message = diagnosticValue(error.path("message"));
        return message != null ? message : diagnosticValue(error.path("detail"));
    }

    private static String diagnosticValue(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) return null;
        String message = value.isTextual() || value.isValueNode() ? value.asText() : value.toString();
        message = message.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        if (message.isBlank()) return null;
        message = message
                .replaceAll("(?i)(bearer\\s+)[^\\s,;]+", "$1[redigido]")
                .replaceAll("(?i)(token|password|senha|authorization)\\s*[:=]\\s*[^\\s,;]+", "$1=[redigido]")
                .replaceAll("\\b[0-9]{6,}\\b", "[número]");
        return message.length() <= 360 ? message : message.substring(0, 360) + "…";
    }

    private static String validationMessage(String message, Entry entry) {
        if (message.toLowerCase(Locale.ROOT).contains("tipo de documento")) {
            String field = entry.columns().stream().map(Column::name)
                    .filter(name -> name.equalsIgnoreCase("NR_SEQ_TIPO_DOCUMENTO"))
                    .findFirst().orElse("Tipo de Documento");
            return "Para gravar o atributo " + entry.attribute() + " na tabela " + entry.tableName()
                    + ", informe " + field + ". Retorno do Tasy: " + message;
        }
        return "O Tasy rejeitou o preenchimento do atributo " + entry.attribute() + " na tabela "
                + entry.tableName() + ". Retorno do Tasy: " + message;
    }

    private static JsonNode unwrap(JsonNode v) { return v.isObject() ? v.path("value") : v; }

    private static boolean matches(JsonNode node, Object value) {
        JsonNode actual = unwrap(node);
        if (value instanceof Number) return (actual.isIntegralNumber() || actual.isTextual())
                && actual.asText().matches("[0-9]{1,18}") && Long.parseLong(actual.asText()) == ((Number)value).longValue();
        return actual.isTextual() && value.equals(actual.textValue());
    }

    private static JsonNode find(JsonNode n, String key, Object parent, long id, int depth) {
        if (depth > 20 || !n.isContainerNode()) return null;
        if (n.isObject() && matches(n.path("NR_SEQUENCIA"), id) && matches(n.path(key), parent)) return n;
        for (JsonNode child : n) {
            JsonNode found = find(child, key, parent, id, depth + 1);
            if (found != null) return found;
        }
        return null;
    }
}
