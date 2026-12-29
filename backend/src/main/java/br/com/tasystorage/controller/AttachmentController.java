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

    public AttachmentController(IntegrationRegistry registry, TasySettings tasy, SessionManager sessions,
                                PanelClient panels, FileValidator files) {
        this.metadata = registry.attachments();
        this.tasy = tasy;
        this.sessions = sessions;
        this.panels = panels;
        this.files = files;
    }

    public record Lookup(Integer viewCode, String attribute) {}
    public record Context(boolean success, int viewCode, String attribute, int panelCode, String tableName,
                          String storageName, String fkAttribute, String fkType, int fkLength,
                          List<Column> additionalFields, String tasyUser, boolean canPersist, boolean authenticated, String source) {}
    public record Result(boolean success, UUID requestId, String storagePath, long sequence, String fileName,
                         String contentType, int size, long processingTimeMs) {}

    @PostMapping(value = "/lookup", consumes = "application/json", produces = "application/json")
    @Operation(summary = "Consulta o Storage no Oracle por visão e atributo e valida a sessão técnica sem enviar um arquivo")
    public Context lookup(@AuthenticationPrincipal Consumer consumer, @RequestBody Lookup input,
                          HttpServletRequest request) {
        var target = metadata.resolve(consumer, input.viewCode(), input.attribute(), false);
        var e = target.entry();
        context(Trace.of(request), e);
        boolean authenticated = true;
        try {
            sessions.acquire();
        } catch (ApiException ex) {
            if (ex.failure != Failure.SERVICE_UNAVAILABLE && ex.failure != Failure.TASY_TIMEOUT) throw ex;
            authenticated = false;
        }
        String user = Credentials.read(tasy.credentialsFile()).username();
        return new Context(true, e.viewCode(), e.attribute(), e.panelCode(), e.tableName(),
                e.storageName(), target.fk().name(), target.fk().type(), target.fk().length(),
                List.copyOf(target.extras().values()), user, authenticated && target.canWrite(consumer), authenticated, "ORACLE");
    }

    @PostMapping(value = "/attachments", consumes = "application/json", produces = "application/json")
    @Operation(summary = "Inclui um anexo no painel Tasy e confirma sua URI pela releitura do vínculo")
    public Result attach(@AuthenticationPrincipal Consumer consumer, @RequestBody @Valid AttachmentRequest input,
                         HttpServletRequest request) {
        var target = metadata.resolve(consumer, input.viewCode(), input.attribute(), true);
        var trace = Trace.of(request);
        context(trace, target.entry());
        var values = target.values(input.fk(), input.additionalFields());
        byte[] data = files.decode(input.file(target.entry().panelCode()), trace);
        var saved = panels.insert(target, input, values, data);
        return new Result(true, trace.id, saved.path(), saved.sequence(), input.fileName(),
                trace.mime, data.length, trace.elapsed());
    }

    private static void context(Trace trace, AttachmentCatalog.Entry e) {
        trace.view = e.viewCode();
        trace.attribute = e.attribute();
        trace.panel = e.panelCode();
    }
}
