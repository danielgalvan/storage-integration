package br.com.tasystorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import br.com.tasystorage.dto.UploadRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.*;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;

@SpringBootTest(properties = {"tasy.timeout-seconds=2", "tasy.refresh-feature-code=88", "storage.allow-session-test=true",
        "tasy.refresh-active-feature-code=89", "tasy.refresh-feature-route=simulator"})
@AutoConfigureMockMvc
class ApiTest {
    private static final String BASE = "/api/v1/storage";
    private static final String PATH = "tasy-storage://files/test/item.txt";
    private static final String KEY = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(new SecureRandom().generateSeed(32));
    private static final AtomicInteger posts = new AtomicInteger();
    private static final AtomicInteger renewals = new AtomicInteger();
    private static final HttpServer server;
    private static volatile String reply;
    private static volatile int code;
    private static volatile String form;
    private static volatile Headers headers, refreshHeaders;
    private static volatile String refreshBody;
    private static final Path folder;

    static {
        try {
            folder = Files.createTempDirectory("storage-test");
            Files.writeString(folder.resolve("creds.yml"), "tasy:\n  username: simulated\n  password: " + UUID.randomUUID());
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(KEY.getBytes()));
            Files.writeString(folder.resolve("users.yml"), """
                    integrations:
                      - name: LOCAL
                        enabled: true
                        api-key-hash: "%s"
                        allowed-views: [7, 8, 9]
                        allowed-panels: [12]
                        allowed-attributes: [FILE]
                    destinations:
                      - view-code: 7
                        panel-code: 12
                        attribute: FILE
                        standalone-confirmed: true
                        feature-code: 66
                        path-prefix: "tasy-storage://files/test/"
                      - view-code: 8
                        panel-code: 12
                        attribute: FILE
                        standalone-confirmed: false
                    """.formatted(hash));
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/TasyAppServer/resources/", ApiTest::handle);
            server.start();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("tasy.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/TasyAppServer");
        registry.add("storage.integrations-file", () -> folder.resolve("users.yml"));
        registry.add("tasy.credentials-file", () -> folder.resolve("creds.yml"));
    }

    private static void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String answer;
            int status = 200;
            switch (exchange.getRequestURI().getPath().substring("/TasyAppServer/resources/".length())) {
                case "public/security/oauth" -> {
                    if (!body.contains("\"username\":\"simulated\"") || !body.contains("\"scope\":\"WTASY\"")
                            || !body.contains("\"ipMachine\"")) status = 400;
                    exchange.getResponseHeaders().add("Set-Cookie", "session=one; HttpOnly; Path=/");
                    exchange.getResponseHeaders().add("xsrf-token", "csrf");
                    answer = "{\"access_token\":\"initial\",\"refresh_token\":\"reusable\",\"expires_in\":600}";
                }
                case "public/security/oauth/refresh" -> {
                    renewals.incrementAndGet();
                    refreshHeaders = exchange.getRequestHeaders();
                    refreshBody = body;
                    exchange.getResponseHeaders().add("Set-Cookie", "session=two; HttpOnly");
                    answer = "{\"access_token\":\"renewed\",\"expires_in\":600}";
                }
                case "files" -> {
                    posts.incrementAndGet();
                    headers = exchange.getRequestHeaders();
                    form = body;
                    status = code;
                    answer = reply;
                    if (status == 0) {
                        try { Thread.sleep(3200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                        status = 200;
                    }
                }
                case "public/system/info" -> answer = "[\"simulated\"]";
                default -> { answer = ""; status = 404; }
            }
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void reset() {
        reply = "{\"file\":\"" + PATH + "\"}";
        code = 200;
    }

    @AfterAll
    static void stop() throws IOException {
        server.stop(0);
        Files.deleteIfExists(folder.resolve("creds.yml"));
        Files.deleteIfExists(folder.resolve("users.yml"));
        Files.deleteIfExists(folder);
    }

    private ResultActions send(int view, Integer panel, String attr, String encoded) throws Exception {
        var input = new UploadRequest(panel, view, attr, "ação.txt", "text/plain", encoded);
        return mvc.perform(post(BASE + "/upload").header("X-API-Key", KEY)
                .contentType("application/json").content(mapper.writeValueAsBytes(input)));
    }

    private ResultActions upload() throws Exception {
        return send(7, 12, "FILE", "SGVsbG8=");
    }

    @Test
    void sessionCheckRequiresKeyAndNeverReturnsSecretsOrUploads() throws Exception {
        int before = posts.get();
        mvc.perform(post(BASE + "/test-session")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/test-session").header("X-API-Key", KEY)).andExpect(status().isOk())
                .andExpect(content().json("{\"authenticated\":true,\"success\":true}",
                        org.springframework.test.json.JsonCompareMode.STRICT))
                .andExpect(header().doesNotExist("Set-Cookie"));
        assertThat(posts.get()).isEqualTo(before);
    }

    @Test
    void documentationHealthAndProbe() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.apiKey.name").value("X-API-Key"));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get(BASE + "/status").header("X-API-Key", KEY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.tasyReachable").value(true));
    }

    @Test
    void cors() throws Exception {
        for (var origin : List.of("http://localhost:5175", "https://outside.invalid")) {
            mvc.perform(options(BASE + "/upload").header("Origin", origin)
                    .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "X-API-Key"))
                    .andExpect(status().is(origin.startsWith("http:") ? 200 : 403));
        }
    }

    @Test
    void keys() throws Exception {
        mvc.perform(post(BASE + "/upload")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_API_KEY"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
        mvc.perform(get(BASE + "/status").header("X-API-Key", "x".repeat(43))).andExpect(status().isUnauthorized());
    }

    @Test
    void permissionsAndContextBeforeTasy() throws Exception {
        int before = posts.get();
        send(1, 12, "FILE", "YQ==").andExpect(status().isForbidden());
        send(7, 14, "FILE", "YQ==").andExpect(status().isForbidden());
        send(7, null, "FILE", "YQ==").andExpect(status().isForbidden());
        send(7, 12, "OTHER", "YQ==").andExpect(status().isForbidden());
        send(0, 12, "FILE", "YQ==").andExpect(status().isUnprocessableEntity());
        send(9, 12, "FILE", "YQ==").andExpect(status().isUnprocessableEntity());
        send(8, 12, "FILE", "YQ==").andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("STORAGE_DESTINATION_UNCONFIRMED"));
        send(7, 12, "FILE", "====").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_BASE64"));
        assertThat(posts.get()).isEqualTo(before);
    }

    @Test
    void multipartAndResult() throws Exception {
        upload().andExpect(status().isOk()).andExpect(jsonPath("$.storagePath").value(PATH))
                .andExpect(jsonPath("$.size").value(5)).andExpect(jsonPath("$.processingTimeMs").isNumber())
                .andExpect(header().exists("X-Request-ID"));
        assertThat(headers.getFirst("Authorization")).startsWith("BEARER ");
        assertThat(headers.getFirst("Cookie")).contains("session=").doesNotContain("HttpOnly");
        assertThat(headers.getFirst("feature-code")).isEqualTo("66");
        assertThat(headers.getFirst("X-API-Key")).isNull();
        String boundary = headers.getFirst("Content-Type").split("boundary=")[1];
        assertThat(form).isEqualTo("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; "
                + "filename=\"ação.txt\"\r\nContent-Type: text/plain\r\n\r\nHello\r\n--" + boundary + "--\r\n");
    }

    @Test
    void renewOnlyOnNextRequest() throws Exception {
        int start = posts.get(), count = renewals.get();
        code = 401;
        upload().andExpect(status().isBadGateway());
        assertThat(posts.get()).isEqualTo(start + 1);
        code = 200;
        upload().andExpect(status().isOk());
        assertThat(renewals.get()).isEqualTo(count + 1);
        assertThat(refreshBody).contains("\"refreshToken\":\"reusable\"", "\"accessToken\"");
        assertThat(refreshHeaders.getFirst("Cookie")).contains("Authorization=BEARER+", "crsftoken=csrf");
        assertThat(refreshHeaders.getFirst("xsrf-token")).isEqualTo("csrf");
        assertThat(refreshHeaders.getFirst("feature-route")).isEqualTo("simulator");
        assertThat(headers.getFirst("Authorization")).isEqualTo("BEARER renewed");
        assertThat(headers.getFirst("Cookie")).contains("session=two");
    }

    @ParameterizedTest
    @CsvSource({"0,504,TASY_TIMEOUT","500,502,TASY_STORAGE_ERROR","403,502,TASY_STORAGE_ERROR","503,503,SERVICE_UNAVAILABLE"})
    void noAutomaticReplay(int remote, int expected, String error) throws Exception {
        int before = posts.get();
        code = remote;
        reply = "confidential";
        String body = upload().andExpect(status().is(expected)).andExpect(jsonPath("$.errorCode").value(error))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("confidential", "stackTrace", "initial");
        assertThat(posts.get()).isEqualTo(before + 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "not JSON", "{\"file\":\"tasy-storage://files/tmp/a\"}",
            "\"https://example.com\"", "\"tasy-storage://files/test/%2e%2e/tmp\""})
    void unknownDestination(String response) throws Exception {
        reply = response;
        upload().andExpect(status().isBadGateway()).andExpect(jsonPath("$.errorCode").value("STORAGE_DESTINATION_UNCONFIRMED"))
                .andExpect(jsonPath("$.storagePath").doesNotExist());
    }

    @Test
    void acceptedFormats() throws Exception {
        for (String format : List.of("\"%s\"", "[\"%s\"]", "{\"stored\":\"%s\"}")) {
            reply = format.formatted(PATH);
            upload().andExpect(status().isOk()).andExpect(jsonPath("$.storagePath").value(PATH));
        }
    }

    @Test
    void largeStringExceedsJacksonDefaultButFitsLimit() throws Exception {
        byte[] bytes = new byte[16 * 1024 * 1024];
        Arrays.fill(bytes, (byte)'x');
        send(8, 12, "FILE", Base64.getEncoder().encodeToString(bytes))
                .andExpect(jsonPath("$.errorCode").value("STORAGE_DESTINATION_UNCONFIRMED"));
    }
}
