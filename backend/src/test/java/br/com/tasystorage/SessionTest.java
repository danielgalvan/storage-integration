package br.com.tasystorage;

import static br.com.tasystorage.exception.Failure.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import br.com.tasystorage.config.TasySettings;
import br.com.tasystorage.exception.*;
import br.com.tasystorage.tasy.TasyHttp;
import br.com.tasystorage.tasy.authentication.*;
import br.com.tasystorage.tasy.session.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SessionTest {
    @TempDir Path temp;
    TasySettings settings;
    TasyAuthClient auth;
    Clock clock;
    SessionManager manager;
    TasySession first = new TasySession("one", "ref", Instant.ofEpochSecond(50), Map.of(), "");
    TasySession second = new TasySession("two", "ref", Instant.ofEpochSecond(90), Map.of(), "");

    @BeforeEach
    void setup() throws Exception {
        settings = new TasySettings(URI.create("http://localhost"), temp.resolve("credentials.yml"), 2,
                "local", "", "", "WTASY", "America/Sao_Paulo", "", "", "", 60);
        change();
        auth = mock(TasyAuthClient.class);
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.EPOCH);
        manager = new SessionManager(settings, auth, clock);
    }

    private void change() throws Exception {
        Files.writeString(settings.credentialsFile(), "tasy:\n  username: mock\n  password: " + UUID.randomUUID());
    }

    @Test
    void concurrentRequestsUseOneLoginAndOneRefresh() throws Exception {
        when(auth.login(any())).thenReturn(first);
        when(auth.refresh(first)).thenReturn(Optional.of(second));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var jobs = Collections.<Callable<TasySession>>nCopies(32, manager::acquire);
            for (var result : pool.invokeAll(jobs)) assertThat(result.get()).isSameAs(first);
            when(clock.instant()).thenReturn(Instant.ofEpochSecond(51));
            for (var result : pool.invokeAll(jobs)) assertThat(result.get()).isSameAs(second);
        }
        verify(auth, times(1)).login(any());
        verify(auth, times(1)).refresh(first);
    }

    @Test
    void reopensFileAfterRefreshRejection() throws Exception {
        when(auth.login(any())).thenReturn(first, second);
        when(auth.refresh(first)).thenReturn(Optional.empty());
        manager.acquire();
        change();
        var updated = Credentials.read(settings.credentialsFile());
        manager.unauthorized(first);
        assertThat(manager.acquire()).isSameAs(second);
        verify(auth).login(updated);
    }

    @ParameterizedTest
    @CsvSource({"Senha expirada,TASY_PASSWORD_EXPIRED","Usuário bloqueado,TASY_USER_LOCKED",
            "Acesso inválido,TASY_AUTHENTICATION_FAILED"})
    @SuppressWarnings("unchecked")
    void deniesUntilFileChanges(String detail, Failure error) throws Exception {
        TasyHttp http = mock(TasyHttp.class);
        when(http.request(anyString())).thenAnswer(i -> HttpRequest.newBuilder(settings.baseUrl()));
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(401);
        when(response.body()).thenReturn(detail.getBytes());
        when(http.send(any(), any())).thenReturn(response);
        var client = new TasyAuthClient(settings, http, new ObjectMapper(), clock);
        var sessions = new SessionManager(settings, client, clock);
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(sessions::acquire).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.failure).isEqualTo(error));
        }
        verify(http).send(any(), any());
        change();
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"access_token\":\"new\"}".getBytes());
        when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (k, v) -> true));
        assertThat(sessions.acquire().access()).isEqualTo("new");
    }

    @Test
    void emptyCredentialsDoNotContactTasyOrDelayCorrectedFile() throws Exception {
        Files.writeString(settings.credentialsFile(), "tasy:\n  username: simulated\n  password: \"\"");
        assertThatThrownBy(manager::acquire).hasMessage(TASY_CREDENTIALS_UNAVAILABLE.message);
        verifyNoInteractions(auth);
        change();
        when(auth.login(any())).thenReturn(first);
        assertThat(manager.acquire()).isSameAs(first);
    }

    @Test
    void networkFailurePausesRequests() {
        when(auth.login(any())).thenThrow(TASY_TIMEOUT.error()).thenReturn(first);
        assertThatThrownBy(manager::acquire).hasMessage(TASY_TIMEOUT.message);
        assertThatThrownBy(manager::acquire).hasMessage(SERVICE_UNAVAILABLE.message);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(31));
        assertThat(manager.acquire()).isSameAs(first);
    }
}
