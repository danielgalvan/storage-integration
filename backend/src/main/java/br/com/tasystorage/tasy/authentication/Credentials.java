package br.com.tasystorage.tasy.authentication;

import br.com.tasystorage.config.YamlFiles;
import br.com.tasystorage.exception.Failure;
import java.nio.file.Path;

public record Credentials(String username, String password) {
    private record FileContent(Credentials tasy) {}

    public static Credentials read(Path source) {
        try {
            var c = YamlFiles.read(source, FileContent.class).tasy();
            if (c.username.isBlank() || c.password.isBlank()) throw new IllegalArgumentException();
            return c;
        } catch (Exception e) {
            throw Failure.TASY_CREDENTIALS_UNAVAILABLE.error();
        }
    }

    @Override
    public String toString() {
        return "Credentials[redacted]";
    }
}
