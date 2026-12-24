package br.com.tasystorage;

import static org.assertj.core.api.Assertions.*;
import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.StorageSettings;
import br.com.tasystorage.controller.Trace;
import br.com.tasystorage.dto.UploadRequest;
import br.com.tasystorage.exception.*;
import br.com.tasystorage.validation.FileValidator;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileValidatorTest {
    private final FileValidator validator = new FileValidator(new StorageSettings(Path.of("."), 5, 2, List.of()));

    private byte[] decode(String name, String data) {
        return validator.decode(new UploadRequest(null, 1, "FILE", name, "text/plain", data), new Trace());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SGVsbG8=", "data:text/plain;base64,SGVsbG8=", "SGVs\r\nbG8=\n"})
    void valid(String value) {
        assertThat(decode("teste.txt", value)).isEqualTo("Hello".getBytes());
    }

    @Test
    void invalidFiles() {
        fails("a.txt", "", EMPTY_FILE);
        fails("a.txt", "ab%?", INVALID_BASE64);
        fails("a.txt", "AA=A", INVALID_BASE64);
        fails("a.txt", "SGVsbG8h", FILE_TOO_LARGE);
        fails("a.pdf", "YQ==", INVALID_CONTENT_TYPE);
        fails("a.txt", "data:image/jpeg;base64,YQ==", INVALID_CONTENT_TYPE);
        fails("a.txt", "/w==", INVALID_CONTENT_TYPE);
        fails("../a.txt", "YQ==", INVALID_FILE_NAME);
        fails("C:\\foo.txt", "YQ==", INVALID_FILE_NAME);
        fails("a\r\nx.txt", "YQ==", INVALID_FILE_NAME);
        fails("x.html", "YQ==", INVALID_CONTENT_TYPE);
    }

    private void fails(String name, String data, Failure failure) {
        assertThatThrownBy(() -> decode(name, data)).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.failure).isEqualTo(failure));
    }
}
