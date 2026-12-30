package br.com.tasystorage.tasy.authentication;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.TasySettings;
import br.com.tasystorage.tasy.TasyHttp;
import br.com.tasystorage.tasy.session.TasySession;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class TasyAuthClient {
    private static final Logger LOG = LoggerFactory.getLogger(TasyAuthClient.class);
    private static final String OAUTH = "/resources/public/security/oauth";
    private final TasySettings config;
    private final TasyHttp http;
    private final ObjectMapper mapper;
    private final Clock clock;

    public TasyAuthClient(TasySettings config, TasyHttp http, ObjectMapper mapper, Clock clock) {
        this.config = config;
        this.http = http;
        this.mapper = mapper;
        this.clock = clock;
    }

    public TasySession login(Credentials credentials) {
        var body = Map.of("username", credentials.username(), "password", credentials.password(),
                "computerName", config.computerName(), "osUsername", config.osUsername(), "scope", config.scope(),
                "timezone", config.timezone(), "ipMachine", config.ipMachine());
        return exchange(http.request(OAUTH).header("Content-Type", "application/json"), body, null);
    }

    // Vazio somente se o refresh foi recusado explicitamente. Falhas de rede não provocam outro login.
    public Optional<TasySession> refresh(TasySession previous) {
        var cookies = new LinkedHashMap<>(previous.cookies());
        cookies.put("Authorization", "BEARER+" + previous.access());
        var request = http.withOrigin(OAUTH + "/refresh").header("Content-Type", "application/json;charset=UTF-8")
                .header("locale-customization", "all").header("tasybackendversion", "dev");
        optional(request, "active-feature-code", config.refreshActiveFeatureCode());
        optional(request, "feature-code", config.refreshFeatureCode());
        optional(request, "feature-route", config.refreshFeatureRoute());
        if (!previous.xsrf().isBlank()) {
            cookies.put("crsftoken", previous.xsrf());
            request.header("xsrf-token", previous.xsrf()).header("crsftoken", previous.xsrf());
        }
        request.header("Cookie", TasySession.cookieHeader(cookies));
        return Optional.ofNullable(exchange(request,
                Map.of("refreshToken", previous.refresh(), "accessToken", previous.access()), previous));
    }

    private void optional(HttpRequest.Builder request, String header, String value) {
        if (value != null && !value.isBlank()) request.header(header, value);
    }

    private TasySession exchange(HttpRequest.Builder request, Map<String, String> body, TasySession previous) {
        try {
            var response = http.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body)))
                    .build(), SERVICE_UNAVAILABLE);
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                LOG.warn("Tasy OAuth returned HTTP {}", status);
                checkAccountError(response.body());
                if (previous != null && (status == 400 || status == 401 || status == 403)) return null;
                if (status >= 500) throw SERVICE_UNAVAILABLE.error();
                throw TASY_AUTHENTICATION_FAILED.error();
            }
            JsonNode token = mapper.readTree(response.body());
            String access = token.path("access_token").asText("");
            if (access.isBlank() || !access.matches("[!-~&&[^;]]+")) {
                checkAccountError(response.body());
                throw TASY_AUTHENTICATION_FAILED.error();
            }
            String refresh = token.path("refresh_token").asText("");
            if (refresh.isBlank() && previous != null) refresh = previous.refresh();
            var cookies = new LinkedHashMap<String, String>();
            if (previous != null) cookies.putAll(previous.cookies());
            for (String header : response.headers().allValues("Set-Cookie")) {
                String[] pair = header.split(";", 2)[0].trim().split("=", 2);
                if (pair.length == 2) {
                    if (pair[1].isEmpty()) cookies.remove(pair[0]);
                    else cookies.put(pair[0], pair[1]);
                }
            }
            String xsrf = response.headers().firstValue("xsrf-token").orElseGet(() ->
                    cookies.getOrDefault("xsrf-token", cookies.getOrDefault("crsftoken", previous == null ? "" : previous.xsrf())));
            if (previous != null && !xsrf.isBlank()) cookies.put("crsftoken", xsrf);
            long ttl = Math.min(token.path("expires_in").asLong(config.fallbackTtlSeconds()), 86400L);
            if (ttl < 1) throw TASY_AUTHENTICATION_FAILED.error();
            return new TasySession(access, refresh, clock.instant().plusSeconds(ttl - Math.min(30, ttl / 5)),
                    Map.copyOf(cookies), xsrf);
        } catch (IOException | IllegalArgumentException e) {
            throw TASY_AUTHENTICATION_FAILED.error();
        }
    }

    // A referência não diferencia esses erros. Somente mensagens explícitas são classificadas.
    private void checkAccountError(byte[] body) {
        String text = Normalizer.normalize(new String(body, StandardCharsets.UTF_8), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replace('_', ' ');
        if (text.contains("senha expirada") || text.contains("senha vencida") || text.contains("password expired"))
            throw TASY_PASSWORD_EXPIRED.error();
        if (text.contains("usuario bloqueado") || text.contains("user locked") || text.contains("account locked"))
            throw TASY_USER_LOCKED.error();
    }
}
