package br.com.tasystorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static org.mockito.Mockito.*;
import br.com.tasystorage.config.OracleMetadata;
import br.com.tasystorage.config.AttachmentCatalog.Column;
import br.com.tasystorage.config.AttachmentCatalog.Entry;
import br.com.tasystorage.exception.Failure;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
    private static final String PATH = "tasy-storage://TEST_FILES.22222222-2222-2222-2222-222222222222/item.txt?item.txt";
    private static final String KEY = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(new SecureRandom().generateSeed(32));
    private static final String TEMP = "tasy-storage://11111111-1111-1111-1111-111111111111.11111111-1111-1111-1111-111111111111/tmp.txt";
    private static final String FINAL = "tasy-storage://TEST_FILES.22222222-2222-2222-2222-222222222222/item.txt?item.txt";
    private static final List<String> actions = new CopyOnWriteArrayList<>();
    private static volatile String inserted;
    private static volatile String reread = FINAL;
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
                case "schematic/demo/dbpanels/12/new-record" -> {
                    actions.add("new-record");
                    answer = """
                            {"dados":{"registro":{"NR_SEQUENCIA":89,"CD_OWNER":"0012","DEFAULT_FIELD":"S"},"paramsByName":{"fromTasy":true}}}
                            """;
                }
                case "schematic/demo/dbpanels/12/persist" -> {
                    actions.add("persist");
                    inserted = body;
                    answer = "{\"dados\":{}}";
                }
                case "schematic/demo/dbpanels/12/datasource" -> {
                    actions.add("datasource");
                    answer = """
                            {"dados":[{"NR_SEQUENCIA":{"value":89},"CD_OWNER":"0012","NR_TYPE":2,"FILE":"%s"}]}
                            """.formatted(reread);
                }
                case "files" -> {
                    actions.add("files");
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

    @MockitoBean OracleMetadata oracle;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void reset() {
        reply = "{\"file\":\"" + PATH + "\"}";
        code = 200;
        actions.clear();
        reread = FINAL;
        List<Column> fields = List.of(new Column("CD_OWNER", "VARCHAR2", 10, "S", "S"),
                new Column("NR_TYPE", "NUMBER", 0, "S", "S"));
        when(oracle.find(22, "FILE")).thenReturn(List.of(new Entry(22, 12, "FILE", 32, "demo", 30,
                "DOCS", "TEST_FILES", 255, fields)));
        when(oracle.find(23, "FILE")).thenReturn(List.of(new Entry(23, 12, "FILE", 32, "demo", 30,
                "DOCS", null, 255, fields)));
        when(oracle.find(7, "FILE")).thenReturn(List.of(new Entry(7, 12, "FILE", 66, "demo", 30,
                "DOCS", "TEST_FILES", 255, fields)));
        when(oracle.find(8, "FILE")).thenReturn(List.of(new Entry(8, 12, "FILE", 66, "demo", 30,
                "DOCS", "TEMP", 255, fields)));
    }

    @AfterAll
    static void stop() throws IOException {
        server.stop(0);
        Files.deleteIfExists(folder.resolve("creds.yml"));
        Files.deleteIfExists(folder.resolve("users.yml"));
        Files.deleteIfExists(folder);
    }

    private ResultActions contextCall(String route, Map<String, Object> input) throws Exception {
        return mvc.perform(post(BASE + "/" + route).header("X-API-Key", KEY)
                .contentType("application/json").content(mapper.writeValueAsBytes(input)));
    }

    @Test
    void lookupResolvesPanelAndStorageWithoutUpload() throws Exception {
        contextCall("lookup", Map.of("viewCode",22,"attribute","FILE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.panelCode").value(12)).andExpect(jsonPath("$.storageName").value("TEST_FILES"))
                .andExpect(jsonPath("$.tasyUser").value("simulated")).andExpect(jsonPath("$.fkAttribute").value("CD_OWNER"))
                .andExpect(jsonPath("$.canPersist").value(true));
        contextCall("lookup", Map.of("viewCode",23,"attribute","FILE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.canPersist").value(false));
        contextCall("lookup", Map.of("viewCode",55,"attribute","FILE")).andExpect(status().isUnprocessableEntity());
        assertThat(actions).isEmpty();
    }

    @Test
    void lookupOutsideWriteRulesAcceptsMultiplePanelsAndForeignKeys() throws Exception {
        var fields = List.of(new Column("FK_ONE", "NUMBER", 0, "S", "S"), new Column("FK_TWO", "NUMBER", 0, "S", "S"));
        when(oracle.find(55, "OTHER")).thenReturn(List.of(
                new Entry(55, 101, "OTHER", 8, "demo", 1, "DOCS", "CONTRACTS", 255, fields),
                new Entry(55, 102, "OTHER", 9, "other", 1, "DOCS", "CONTRACTS", 255, fields)));
        var input = Map.<String, Object>of("viewCode",55,"attribute","OTHER");
        contextCall("lookup", input).andExpect(status().isOk())
                .andExpect(jsonPath("$.storageValid").value(true)).andExpect(jsonPath("$.storageName").value("CONTRACTS"))
                .andExpect(jsonPath("$.panelCodes.length()").value(2)).andExpect(jsonPath("$.panelCode").value(101))
                .andExpect(jsonPath("$.canPersist").value(true));
        var post = attachment();
        post.putAll(input);
        contextCall("attachments", post).andExpect(status().isUnprocessableEntity());
        verify(oracle, times(1)).find(55,"OTHER");
        assertThat(actions).isEmpty();
    }

    @Test
    void lookupWithoutStorageDoesNotRequireAnInsertablePanelOrFk() throws Exception {
        when(oracle.find(56, "TITLE")).thenReturn(List.of(
                new Entry(56, 0, "TITLE", 0, null, 0, "DOCS", null, 0, List.of())));
        contextCall("lookup", Map.of("viewCode",56,"attribute","TITLE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.storageValid").value(false)).andExpect(jsonPath("$.canPersist").value(false));
        contextCall("lookup", Map.of("viewCode",56,"attribute","A' OR 1=1")).andExpect(status().isUnprocessableEntity());
        mvc.perform(post(BASE + "/lookup").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        assertThat(actions).isEmpty();
    }

    @Test
    void lookupQueriesAgainAndRejectsStaleResultsOnDatabaseFailure() throws Exception {
        var input = Map.<String, Object>of("viewCode", 22, "attribute", "FILE");
        contextCall("lookup", input).andExpect(status().isOk()).andExpect(jsonPath("$.source").value("ORACLE"));
        doThrow(Failure.ORACLE_UNREACHABLE.error()).when(oracle).find(22, "FILE");
        contextCall("lookup", input).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("ORACLE_UNREACHABLE"))
                .andExpect(jsonPath("$.storageName").doesNotExist());
        verify(oracle, times(2)).find(22, "FILE");
        assertThat(actions).isEmpty();
    }

    private Map<String,Object> attachment() {
        return new HashMap<>(Map.of("viewCode",22,"attribute","FILE","fk","0012",
                "additionalFields",Map.of("NR_TYPE",2),"fileName","doc.txt","contentType","text/plain","base64","SGVsbG8="));
    }

    @Test
    void insertReturnsOnlyTheConfirmedFile() throws Exception {
        reply = mapper.writeValueAsString(List.of(TEMP));
        contextCall("attachments",attachment()).andExpect(status().isOk())
                .andExpect(jsonPath("$.sequence").value(89)).andExpect(jsonPath("$.storagePath").value(FINAL));
        assertThat(actions).containsExactly("new-record","files","persist","datasource");
        var body = mapper.readTree(inserted);
        assertThat(body.at("/registro/CD_OWNER").asText()).isEqualTo("0012");
        assertThat(body.at("/registro/NR_TYPE").intValue()).isEqualTo(2);
        assertThat(body.at("/registro/DEFAULT_FIELD").asText()).isEqualTo("S");
        assertThat(body.at("/registro/FILE").asText()).isEqualTo(TEMP);
        assertThat(body.at("/attachedFile/FILE/stored").asText()).isEqualTo(TEMP);
        assertThat(body.at("/registroOld/_NEW_RECORD").asBoolean()).isTrue();
        assertThat(body.path("tableName").asText()).isEqualTo("DOCS");
        assertThat(form).doesNotContain("TEST_FILES","CD_OWNER","nm_storage","ds_valores");
    }

    @Test
    void invalidLinkIsRejectedBeforeAnyPanelAction() throws Exception {
        var data = attachment();
        data.put("viewCode",23);
        contextCall("attachments", data).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("STORAGE_DESTINATION_UNCONFIRMED"));
        data.put("viewCode",22);
        for (var fields : List.of(Map.of(), Map.of("FILE","intruso"),Map.of("NR_TYPE",0),Map.of("NR_TYPE",2,"CD_OWNER","2"))) {
            data.put("additionalFields", fields);
            contextCall("attachments",data).andExpect(status().isUnprocessableEntity());
        }
        data = attachment();
        data.put("fk","0013");
        contextCall("attachments", data).andExpect(status().isBadGateway());
        assertThat(actions).containsExactly("new-record");
    }

    @Test
    void noRepostWhenDestinationIsUnconfirmed() throws Exception {
        reply = mapper.writeValueAsString(List.of(TEMP));
        reread = TEMP;
        contextCall("attachments",attachment()).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("TASY_PERSIST_UNCONFIRMED"))
                .andExpect(jsonPath("$.storagePath").doesNotExist());
        assertThat(actions).containsExactly("new-record","files","persist","datasource");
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
    void contextAndStorageAreValidatedBeforeTasy() throws Exception {
        int before = posts.get();
        send(1, 12, "FILE", "YQ==").andExpect(status().isUnprocessableEntity());
        send(7, 14, "FILE", "YQ==").andExpect(status().isUnprocessableEntity());
        send(7, 12, "OTHER", "YQ==").andExpect(status().isUnprocessableEntity());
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
