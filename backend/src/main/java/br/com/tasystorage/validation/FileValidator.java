package br.com.tasystorage.validation;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.StorageSettings;
import br.com.tasystorage.controller.Trace;
import br.com.tasystorage.dto.UploadRequest;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class FileValidator {
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-][\\p{L}\\p{N} ._()\\-]{0,245}\\.[a-zA-Z0-9]{1,5}");
    private static final Map<String, String> TYPES = Map.of(
            "pdf", "application/pdf", "txt", "text/plain", "jpg", "image/jpeg", "jpeg", "image/jpeg",
            "png", "image/png", "gif", "image/gif", "webp", "image/webp");
    private final int limit;

    public FileValidator(StorageSettings settings) {
        limit = settings.maxFileBytes();
    }

    public byte[] decode(UploadRequest request, Trace trace) {
        String name = request.fileName();
        if (!NAME.matcher(name).matches() || name.contains("..") || name.getBytes(StandardCharsets.UTF_8).length > 255
                || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])\\..*")) throw INVALID_FILE_NAME.error();
        String type = TYPES.get(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
        if (type == null || !type.equalsIgnoreCase(request.contentType())) throw INVALID_CONTENT_TYPE.error();
        trace.mime = type;
        String encoded = request.base64();
        int offset = 0;
        if (encoded.regionMatches(true, 0, "data:", 0, 5)) {
            String prefix = "data:" + type + ";base64,";
            if (!encoded.regionMatches(true, 0, prefix, 0, prefix.length())) throw INVALID_CONTENT_TYPE.error();
            offset = prefix.length();
        }
        // Limita a alocação também para dados com muitas quebras de linha.
        byte[] compact = new byte[Math.min(encoded.length() - offset, 4 * ((limit + 2) / 3))];
        int length = 0;
        for (int i = offset; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            if (c == '\r' || c == '\n') continue;
            if (c > 127) throw INVALID_BASE64.error();
            if (length == compact.length) throw FILE_TOO_LARGE.error();
            compact[length++] = (byte)c;
        }
        if (length == 0) throw EMPTY_FILE.error();
        if (length % 4 != 0) throw INVALID_BASE64.error();
        byte[] bytes;
        try {
            ByteBuffer decoded = Base64.getDecoder().decode(ByteBuffer.wrap(compact, 0, length));
            bytes = decoded.array();
        } catch (IllegalArgumentException e) {
            throw INVALID_BASE64.error();
        }
        trace.size = bytes.length;
        if (bytes.length > limit) throw FILE_TOO_LARGE.error();
        if (!matches(type, bytes)) throw INVALID_CONTENT_TYPE.error();
        return bytes;
    }

    private boolean matches(String type, byte[] bytes) {
        return switch (type) {
            case "application/pdf" -> starts(bytes, "%PDF-");
            case "image/png" -> starts(bytes, "\u0089PNG\r\n\u001a\n");
            case "image/jpeg" -> starts(bytes, "\u00ff\u00d8\u00ff");
            case "image/gif" -> starts(bytes, "GIF87a") || starts(bytes, "GIF89a");
            case "image/webp" -> starts(bytes, "RIFF") && bytes.length >= 12
                    && "WEBP".equals(new String(bytes, 8, 4, StandardCharsets.US_ASCII));
            case "text/plain" -> validText(bytes);
            default -> false;
        };
    }

    private boolean starts(byte[] bytes, String signature) {
        return bytes.length >= signature.length()
                && signature.equals(new String(bytes, 0, signature.length(), StandardCharsets.ISO_8859_1));
    }

    private boolean validText(byte[] bytes) {
        for (byte b : bytes) {
            if (b >= 0 && b < 32 && b != 9 && b != 10 && b != 13) return false;
        }
        try {
            var decoder = StandardCharsets.UTF_8.newDecoder();
            var in = ByteBuffer.wrap(bytes);
            var buffer = java.nio.CharBuffer.allocate(4096);
            while (decoder.decode(in, buffer.clear(), true).isOverflow()) {
                // A validação não precisa manter o texto decodificado em memória.
            }
            return !in.hasRemaining();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
