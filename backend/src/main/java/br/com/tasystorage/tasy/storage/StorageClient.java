package br.com.tasystorage.tasy.storage;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.IntegrationRegistry.Destination;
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

    public String upload(Destination destination, UploadRequest input, byte[] bytes) {
        if (!destination.standaloneConfirmed()) throw STORAGE_DESTINATION_UNCONFIRMED.error();
        TasySession session = sessions.acquire();
        String boundary = "----Storage" + UUID.randomUUID();
        String header = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + input.fileName() + "\"\r\nContent-Type: " + input.contentType() + "\r\n\r\n";
        var body = BodyPublishers.ofByteArrays(List.of(header.getBytes(StandardCharsets.UTF_8), bytes,
                ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII)));
        var request = http.withOrigin("/resources/files")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Authorization", "BEARER " + session.access());
        if (!session.cookies().isEmpty()) request.header("Cookie", TasySession.cookieHeader(session.cookies()));
        if (destination.featureCode() != null) request.header("feature-code", destination.featureCode().toString());

        var response = http.send(request.POST(body).build(), TASY_STORAGE_ERROR);
        if (response.statusCode() == 401) {
            sessions.unauthorized(session);
            throw TASY_AUTHENTICATION_FAILED.error();
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw TASY_STORAGE_ERROR.error();
        return confirmedPath(response.body(), destination.pathPrefix());
    }

    String confirmedPath(byte[] body, String prefix) {
        try {
            JsonNode payload = mapper.readTree(body);
            if (payload.isArray()) payload = payload.path(0);
            else if (payload.isObject()) payload = payload.has("file") ? payload.path("file") : payload.path("stored");
            String path = payload.textValue();
            if (path == null || path.length() > 4000 || !path.startsWith(prefix)) throw STORAGE_DESTINATION_UNCONFIRMED.error();
            URI uri = URI.create(path);
            if (!"tasy-storage".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getFragment() != null || uri.getPath().isBlank() || uri.getPath().endsWith("/")
                    || Arrays.asList(uri.getPath().split("/")).contains("..") || uri.getPath().contains("\\")
                    || uri.getPath().chars().anyMatch(Character::isISOControl)) {
                throw STORAGE_DESTINATION_UNCONFIRMED.error();
            }
            return path;
        } catch (IOException | IllegalArgumentException e) {
            throw STORAGE_DESTINATION_UNCONFIRMED.error();
        }
    }
}
