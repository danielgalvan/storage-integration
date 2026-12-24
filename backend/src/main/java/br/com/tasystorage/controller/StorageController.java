package br.com.tasystorage.controller;

import br.com.tasystorage.config.IntegrationRegistry.Consumer;
import br.com.tasystorage.config.StorageSettings;
import br.com.tasystorage.dto.*;
import br.com.tasystorage.exception.*;
import br.com.tasystorage.service.UploadService;
import br.com.tasystorage.tasy.TasyHttp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/storage")
@SecurityRequirement(name = "apiKey")
public class StorageController {
    private final UploadService service;
    private final TasyHttp http;
    private final StorageSettings settings;
    private final boolean allowSessionTest;

    public StorageController(UploadService service, TasyHttp http, StorageSettings settings,
                             @Value("${storage.allow-session-test:false}") boolean allowSessionTest) {
        this.service = service;
        this.http = http;
        this.settings = settings;
        this.allowSessionTest = allowSessionTest;
    }

    @PostMapping(value = "/upload", consumes = "application/json", produces = "application/json")
    @Operation(summary = "Envia um arquivo para um destino homologado", responses = {
            @ApiResponse(responseCode = "200", description = "Localização confirmada",
                    content = @Content(schema = @Schema(implementation = UploadResponse.class))),
            @ApiResponse(responseCode = "default", description = "Falha de validação, autorização ou integração",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))})
    public UploadResponse upload(@AuthenticationPrincipal Consumer consumer, @Valid @RequestBody UploadRequest input,
                                 HttpServletRequest request) {
        return service.upload(consumer, input, Trace.of(request));
    }

    @GetMapping("/status")
    @Operation(summary = "Testa a chave e a disponibilidade HTTP do Tasy sem fazer login")
    public Map<String, Object> status() {
        if (!http.enabled()) {
            return Map.of("backend", "UP", "tasyEnabled", false, "maxFileBytes", settings.maxFileBytes());
        }
        boolean reachable;
        try {
            var response = http.send(http.request("/resources/public/system/info").GET().build(),
                    Failure.SERVICE_UNAVAILABLE);
            reachable = response.statusCode() >= 200 && response.statusCode() < 300;
        } catch (ApiException e) {
            reachable = false;
        }
        return Map.of("backend", "UP", "tasyEnabled", true, "tasyReachable", reachable,
                "sessionTestAvailable", allowSessionTest, "maxFileBytes", settings.maxFileBytes());
    }
}
