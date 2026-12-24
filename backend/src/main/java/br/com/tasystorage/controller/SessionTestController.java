package br.com.tasystorage.controller;

import br.com.tasystorage.exception.Failure;
import br.com.tasystorage.tasy.TasyHttp;
import br.com.tasystorage.tasy.session.SessionManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "storage.allow-session-test", havingValue = "true")
@SecurityRequirement(name = "apiKey")
public class SessionTestController {
    private final TasyHttp http;
    private final SessionManager sessions;

    public SessionTestController(TasyHttp http, SessionManager sessions) {
        this.http = http;
        this.sessions = sessions;
    }

    @PostMapping("/api/v1/storage/test-session")
    @Operation(summary = "Obtém ou reutiliza a sessão técnica do Tasy sem enviar arquivo")
    public Map<String, Boolean> testSession() {
        if (!http.enabled()) throw Failure.SERVICE_UNAVAILABLE.error();
        sessions.acquire();
        return Map.of("success", true, "authenticated", true);
    }
}
