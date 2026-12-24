package br.com.tasystorage.tasy.session;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.TasySettings;
import br.com.tasystorage.exception.*;
import br.com.tasystorage.tasy.authentication.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.Arrays;
import org.springframework.stereotype.Service;

@Service
public class SessionManager {
    private final TasySettings config;
    private final TasyAuthClient auth;
    private final Clock clock;
    private final byte[] salt = new SecureRandom().generateSeed(32);
    private TasySession session;
    private boolean forceRefresh;
    private Instant retryAfter = Instant.MIN;
    private byte[] rejected;
    private Failure rejection;

    public SessionManager(TasySettings config, TasyAuthClient auth, Clock clock) {
        this.config = config;
        this.auth = auth;
        this.clock = clock;
    }

    public synchronized TasySession acquire() {
        if (session != null && !forceRefresh && clock.instant().isBefore(session.renewAt())) return session;
        if (clock.instant().isBefore(retryAfter)) throw SERVICE_UNAVAILABLE.error();
        try {
            if (session != null && !session.refresh().isBlank()) {
                session = auth.refresh(session).orElse(null);
            } else {
                session = null;
            }
            if (session == null) session = login();
            forceRefresh = false;
            return session;
        } catch (ApiException e) {
            if (e.failure == TASY_USER_LOCKED || e.failure == TASY_PASSWORD_EXPIRED) {
                session = null;
                if (rejected == null) block(fingerprint(Credentials.read(config.credentialsFile())), e.failure);
            } else if (e.failure != TASY_AUTHENTICATION_FAILED && e.failure != TASY_CREDENTIALS_UNAVAILABLE) {
                retryAfter = clock.instant().plusSeconds(30);
            }
            throw e;
        }
    }

    private TasySession login() {
        Credentials credentials = Credentials.read(config.credentialsFile());
        byte[] id = fingerprint(credentials);
        if (Arrays.equals(id, rejected)) throw rejection.error();
        try {
            TasySession result = auth.login(credentials);
            rejected = null;
            return result;
        } catch (ApiException e) {
            if (e.failure == TASY_AUTHENTICATION_FAILED || e.failure == TASY_PASSWORD_EXPIRED
                    || e.failure == TASY_USER_LOCKED) block(id, e.failure);
            throw e;
        }
    }

    public synchronized void unauthorized(TasySession failed) {
        if (session == failed) forceRefresh = true;
    }

    private void block(byte[] fingerprint, Failure failure) {
        rejected = fingerprint;
        rejection = failure;
    }

    private byte[] fingerprint(Credentials c) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(salt);
            sha.update(c.username().getBytes(StandardCharsets.UTF_8));
            sha.update((byte) 0);
            return sha.digest(c.password().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw INTERNAL_ERROR.error();
        }
    }
}
