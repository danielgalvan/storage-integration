package br.com.tasystorage.controller;

import br.com.tasystorage.config.*;
import br.com.tasystorage.config.IntegrationRegistry.Consumer;
import br.com.tasystorage.config.AttachmentCatalog.Column;
import br.com.tasystorage.dto.AttachmentRequest;
import br.com.tasystorage.exception.ApiException;
import br.com.tasystorage.exception.Failure;
import br.com.tasystorage.tasy.authentication.Credentials;
import br.com.tasystorage.tasy.session.SessionManager;
import br.com.tasystorage.tasy.storage.PanelClient;
import br.com.tasystorage.validation.FileValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/storage")
@SecurityRequirement(name = "apiKey")
public class AttachmentController {
    private final AttachmentCatalog metadata;
    private final TasySettings tasy;
    private final SessionManager sessions;
    private final PanelClient panels;
    private final FileValidator files;
    private final OracleMetadata oracle;

    public AttachmentController(AttachmentCatalog metadata, TasySettings tasy, SessionManager sessions,
                                PanelClient panels, FileValidator files, OracleMetadata oracle) {
        this.metadata = metadata;
        this.tasy = tasy;
        this.sessions = sessions;
        this.panels = panels;
        this.files = files;
        this.oracle = oracle;
    }

    public record Lookup(Integer viewCode, String attribute) {}
    public record Fields(Integer viewCode, String attribute, Integer panelCode, String fkAttribute,
                         com.fasterxml.jackson.databind.JsonNode fk,
                         Map<String, com.fasterxml.jackson.databind.JsonNode> additionalFields) {}
    public record FieldResult(boolean success, boolean valid, Map<String, String> fieldErrors) {}

    @PostMapping("/validate-fields")
    public FieldResult validateFields(@RequestBody Fields input) {
        var target = metadata.resolveForWrite(input.viewCode(), input.attribute(), input.panelCode(), input.fkAttribute(), null);
        var values = target.values(input.fk(), input.additionalFields());
        var errors = oracle.validateReferences(target.entry(), values);
        return new FieldResult(true, errors.isEmpty(), errors);
    }
    public record Context(boolean success, int viewCode, String attribute, Integer panelCode, List<Integer> panelCodes,
                          List<Column> fkCandidates, String tableName,
                          String storageName, boolean storageValid, String fkAttribute, String fkType, int fkLength,
                          List<Column> additionalFields, String tasyUser, boolean canPersist, boolean canUpload, boolean authenticated, String source) {}
    public record Result(boolean success, UUID requestId, String storagePath, long sequence, int panelCode, String fileName,
                         String contentType, int size, long processingTimeMs) {}

    @PostMapping(value = "/lookup", consumes = "application/json", produces = "application/json")
    @Operation(summary = "Consulta o Storage no Oracle por visão e atributo e valida a sessão técnica sem enviar um arquivo")
    public Context lookup(@AuthenticationPrincipal Consumer consumer, @RequestBody Lookup input,
                          HttpServletRequest request) {
        var target = metadata.lookup(input.viewCode(), input.attribute());
        var e = target.entry();
        Integer panel = e.panelCode();
        var trace = Trace.of(request);
        trace.view = e.viewCode();
        trace.attribute = e.attribute();
        trace.panel = panel;
        boolean authenticated = true;
        try {
            sessions.acquire();
        } catch (ApiException ex) {
            if (ex.failure != Failure.SERVICE_UNAVAILABLE && ex.failure != Failure.TASY_TIMEOUT) throw ex;
            authenticated = false;
        }
        String user = Credentials.read(tasy.credentialsFile()).username();
        var fk = target.fk();
        boolean canUpload = authenticated && e.hasStorage();
        return new Context(true, e.viewCode(), e.attribute(), panel, target.panels(), target.fkCandidates(), e.tableName(),
                e.storageName(), e.hasStorage(), fk == null ? null : fk.name(), fk == null ? null : fk.type(),
                fk == null ? 0 : fk.length(), target.extras(), user,
                authenticated && target.canPersist(), canUpload, authenticated, "ORACLE");
    }

    @PostMapping(value = "/attachments", consumes = "application/json", produces = "application/json")
    @Operation(summary = "Inclui um anexo no painel Tasy e confirma sua URI pela releitura do vínculo")
    public Result attach(@AuthenticationPrincipal Consumer consumer, @RequestBody @Valid AttachmentRequest input,
                         HttpServletRequest request) {
        List<AttachmentCatalog.Target> targets = metadata.resolveForWriteCandidates(input.viewCode(), input.attribute(), input.panelCode(),
                input.fkAttribute(), input.activeFeatureCode());
        var target = targets.getFirst();
        var trace = Trace.of(request);
        context(trace, target.entry());
        var values = target.values(input.fk(), input.additionalFields());
        var errors = oracle.validateReferences(target.entry(), values);
        if (!errors.isEmpty()) throw Failure.INVALID_ATTACHMENT_FIELDS.error(errors.entrySet().stream()
                .map(error -> error.getKey() + ": " + error.getValue()).collect(java.util.stream.Collectors.joining(" ")));
        byte[] data = files.decode(input.file(target.entry().panelCode()), trace);
        var saved = panels.insert(targets, input, values, data);
        trace.panel = saved.panelCode();
        return new Result(true, trace.id, saved.path(), saved.sequence(), saved.panelCode(), input.fileName(),
                trace.mime, data.length, trace.elapsed());
    }

    private static void context(Trace trace, AttachmentCatalog.Entry e) {
        trace.view = e.viewCode();
        trace.attribute = e.attribute();
        trace.panel = e.panelCode();
    }
}
