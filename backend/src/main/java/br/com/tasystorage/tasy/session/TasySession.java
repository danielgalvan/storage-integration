package br.com.tasystorage.tasy.session;

import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

public record TasySession(String access, String refresh, Instant renewAt, Map<String, String> cookies, String xsrf) {
    public static String cookieHeader(Map<String, String> values) {
        return values.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("; "));
    }

    @Override
    public String toString() {
        return "TasySession[redacted]";
    }
}
