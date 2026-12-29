package br.com.tasystorage.tasy.storage;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.AttachmentCatalog.*;
import br.com.tasystorage.dto.AttachmentRequest;
import br.com.tasystorage.exception.*;
import br.com.tasystorage.tasy.TasyHttp;
import br.com.tasystorage.tasy.session.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class PanelClient {
    private final SessionManager sessions;
    private final TasyHttp http;
    private final StorageClient files;
    private final ObjectMapper mapper;

    public PanelClient(SessionManager sessions, TasyHttp http, StorageClient files, ObjectMapper mapper) {
        this.sessions = sessions;
        this.http = http;
        this.files = files;
        this.mapper = mapper;
    }

    public record Saved(long sequence, String path) {
        @Override public String toString() { return "Saved[redacted]"; }
    }

    public Saved insert(Target target, AttachmentRequest input, Map<String, Object> values, byte[] bytes) {
        Entry e = target.entry();
        TasySession session = sessions.acquire();
        String key = target.fk().name();
        Object parent = values.get(key);
        var params = mapper.createObjectNode().put("_schematicObjCode", e.panelCode())
                .put("isToReloadActivationParameters", true).put("cdSetorAtendimento", 0);
        params.set(key, mapper.valueToTree(parent));
        var prepare = base(e, "NEW_RECORD");
        prepare.set("paramsByName", params);
        JsonNode data = post(session, target, "new-record", prepare, TASY_NEW_RECORD_FAILED).path("dados");
        if (!(data.path("registro") instanceof ObjectNode record) || !matches(record.path(key), parent)) {
            throw TASY_NEW_RECORD_FAILED.error();
        }
        JsonNode seq = unwrap(record.path("NR_SEQUENCIA"));
        if (!seq.asText().matches("[1-9][0-9]{0,17}")) throw TASY_NEW_RECORD_FAILED.error();
        long id = Long.parseLong(seq.asText());
        ObjectNode merged = mapper.createObjectNode();
        if (data.path("paramsByName") instanceof ObjectNode returned) merged.setAll(returned);
        merged.setAll(params);
        ObjectNode current = record.deepCopy();
        values.forEach((k,v) -> current.set(k, mapper.valueToTree(v)));

        byte[] uploaded = files.sendFile(session, e.featureCode(), input.file(e.panelCode()), bytes);
        String temporary = files.confirmedPath(uploaded, "tasy-storage://", true);
        if (temporary.length() > e.maxPath()) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        current.put(e.attribute(), temporary);
        var insert = base(e, "INSERT");
        insert.set("paramsByName", merged);
        insert.set("registro", current);
        insert.set("registroOld", record.deepCopy().put("_NEW_RECORD", true));
        insert.putObject("attachedFile").putObject(e.attribute()).put("attribute", e.attribute())
                .put("file", temporary).put("saveOnBase", false).put("stored", temporary);

        // A partir daqui uma falha pode ocorrer depois da inclusão. Nunca repetir ou excluir o anexo.
        try {
            post(session, target, "persist", insert, TASY_PERSIST_UNCONFIRMED);
            var query = mapper.createObjectNode().putNull("actionName").putNull("legendDefinition")
                    .put("pageBegin", 1).put("recordsPerPage", 500).put("saveOrderBy", false).put("tipoAtivacao", 3);
            query.putObject("filterValues");
            query.putObject("functionVariables");
            ObjectNode lookup = params.deepCopy();
            lookup.remove("cdSetorAtendimento");
            query.set("parameters", lookup);
            JsonNode rows = post(session, target, "datasource", query, TASY_PERSIST_UNCONFIRMED);
            JsonNode row = find(rows, key, parent, id, 0);
            if (row == null || !values.entrySet().stream().allMatch(v -> matches(row.path(v.getKey()), v.getValue()))) {
                throw TASY_PERSIST_UNCONFIRMED.error();
            }
            String path = unwrap(row.path(e.attribute())).textValue();
            if (path == null || path.equals(temporary) || path.length() > e.maxPath()) throw TASY_PERSIST_UNCONFIRMED.error();
            StorageClient.validateUri(path, "tasy-storage://" + e.storageName() + ".", false);
            return new Saved(id, path);
        } catch (ApiException | IllegalArgumentException ex) {
            throw TASY_PERSIST_UNCONFIRMED.error();
        }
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
        int active = t.rule().activeFeatureCode() == null ? e.featureCode() : t.rule().activeFeatureCode();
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
            if (response.statusCode() < 200 || response.statusCode() >= 300) throw failure.error();
            if (action.equals("persist") && response.body().length == 0) return mapper.createObjectNode();
            JsonNode result = mapper.readTree(response.body());
            if (result == null || result.isNull() || result.isMissingNode() || !result.path("success").asBoolean(true)
                    || result.hasNonNull("error") || result.hasNonNull("erro")) throw failure.error();
            return result;
        } catch (IOException ex) {
            throw failure.error();
        }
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
