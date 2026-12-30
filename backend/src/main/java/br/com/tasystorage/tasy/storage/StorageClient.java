package br.com.tasystorage.tasy.storage;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.AttachmentCatalog.Entry;
import br.com.tasystorage.dto.UploadRequest;
import br.com.tasystorage.tasy.TasyHttp;
import br.com.tasystorage.tasy.session.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class StorageClient {
    private final SessionManager sessions;
    private final TasyHttp http;
    private final ObjectMapper mapper;

    public StorageClient(SessionManager sessions, TasyHttp http, ObjectMapper mapper) {
        this.sessions = sessions;
        this.http = http;
        this.mapper = mapper;
    }

    public String upload(Entry destination, UploadRequest input, byte[] bytes) {
        if (!destination.hasStorage()) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        String prefix = "tasy-storage://" + destination.storageName() + ".";
        return confirmedPath(sendFile(sessions.acquire(), destination.featureCode(), input, bytes), prefix);
    }

    byte[] sendFile(TasySession session, Integer feature, UploadRequest input, byte[] bytes) {
        String boundary = "----Storage" + UUID.randomUUID();
        String header = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + input.fileName() + "\"\r\nContent-Type: " + input.contentType() + "\r\n\r\n";
        var body = BodyPublishers.ofByteArrays(List.of(header.getBytes(StandardCharsets.UTF_8), bytes,
                ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII)));
        var request = http.withOrigin("/resources/files")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Authorization", "BEARER " + session.access());
        if (!session.cookies().isEmpty()) request.header("Cookie", TasySession.cookieHeader(session.cookies()));
        if (feature != null) request.header("feature-code", feature.toString());

        var response = http.send(request.POST(body).build(), TASY_STORAGE_ERROR);
        if (response.statusCode() == 401) {
            sessions.unauthorized(session);
            throw TASY_AUTHENTICATION_FAILED.error();
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw TASY_STORAGE_ERROR.error();
        return response.body();
    }

    String confirmedPath(byte[] body, String prefix) {
        return confirmedPath(body, prefix, false);
    }

    String confirmedPath(byte[] body, String prefix, boolean temporary) {
        try {
            JsonNode payload = mapper.readTree(body);
            if (payload.isArray()) payload = payload.path(0);
            else if (payload.isObject()) payload = payload.has("file") ? payload.path("file") : payload.path("stored");
            String path = payload.textValue();
            if (path == null || path.length() > 4000 || !path.startsWith(prefix)) throw STORAGE_DESTINATION_UNCONFIRMED.error();
            validateUri(path, prefix, temporary);
            return path;
        } catch (IOException | IllegalArgumentException e) {
            throw STORAGE_DESTINATION_UNCONFIRMED.error();
        }
    }
    private static final String UUID_PART = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";

    static void validateUri(String path, String prefix, boolean temporary) {
        URI uri = URI.create(path.replace(" ", "%20"));
        String authority = uri.getRawAuthority();
        String decoded = uri.getPath();
        if (!path.startsWith(prefix) || !"tasy-storage".equals(uri.getScheme()) || authority == null
                || uri.getRawUserInfo() != null || uri.getFragment() != null || decoded == null
                || decoded.isBlank() || decoded.endsWith("/") || Arrays.asList(decoded.split("/")).contains("..")
                || decoded.contains("\\") || uri.toString().chars().anyMatch(Character::isISOControl)
                || decoded.chars().anyMatch(Character::isISOControl)) {
            throw STORAGE_DESTINATION_UNCONFIRMED.error();
        }
        if (temporary) {
            if (!authority.matches("(" + UUID_PART + ")\\.\\1")) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        } else if (prefix.endsWith(".")) {
            if (!authority.matches("[A-Z][A-Z0-9_]*\\." + UUID_PART)) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        } else if (uri.getHost() == null || path.contains(" ")) {
            throw STORAGE_DESTINATION_UNCONFIRMED.error();
        }
    }
}
