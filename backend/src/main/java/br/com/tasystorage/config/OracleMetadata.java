package br.com.tasystorage.config;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.AttachmentCatalog.Column;
import br.com.tasystorage.config.AttachmentCatalog.Entry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class OracleMetadata {
    private final String sql;
    private final Path settings;

    public OracleMetadata(@Value("${storage.oracle-file:}") String file) throws IOException {
        settings = file.isBlank() ? null : Path.of(file);
        sql = new ClassPathResource("consultar-storage.sql").getContentAsString(StandardCharsets.UTF_8);
    }

    private String setting(Properties file, String name) {
        String key = "ORACLE_OPS_PROJETOS_" + name;
        String value = System.getenv().getOrDefault(key, file.getProperty(key, "")).strip();
        if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"))) value = value.substring(1, value.length()-1);
        if (value.isBlank()) throw ORACLE_CONFIGURATION.error();
        return value;
    }

    private Connection connect() throws SQLException {
        Properties file = new Properties();
        if (settings != null) {
            try (var lines = Files.lines(settings)) {
                lines.filter(line -> line.startsWith("ORACLE_OPS_PROJETOS_")).forEach(line -> {
                    int separator = line.indexOf('=');
                    if (separator > 0) file.setProperty(line.substring(0, separator), line.substring(separator + 1));
                });
            } catch (IOException | UncheckedIOException ex) {
                throw ORACLE_CONFIGURATION.error();
            }
        }
        String host = setting(file, "HOST");
        String port = setting(file, "PORT");
        String service = setting(file, "SERVICE");
        if (!host.matches("[a-zA-Z0-9._-]+") || !port.matches("[0-9]{1,5}") || !service.matches("[a-zA-Z0-9._-]+")) {
            throw ORACLE_CONFIGURATION.error();
        }
        Properties options = new Properties();
        options.setProperty("user", setting(file, "USER"));
        options.setProperty("password", setting(file, "PASSWORD"));
        options.setProperty("oracle.net.CONNECT_TIMEOUT", "5000");
        options.setProperty("oracle.jdbc.ReadTimeout", "12000");
        return DriverManager.getConnection("jdbc:oracle:thin:@//" + host + ":" + port + "/" + service, options);
    }

    public List<Entry> find(int view, String attribute) {
        try (Connection connection = connect();
             PreparedStatement query = connection.prepareStatement(sql)) {
            query.setQueryTimeout(10);
            query.setInt(1, view);
            query.setString(2, attribute);
            try (ResultSet rows = query.executeQuery()) {
                List<Entry> entries = new ArrayList<>();
                Entry current = null;
                while (rows.next()) {
                    if (current == null || current.panelCode() != rows.getInt("painel")) {
                        current = new Entry(view, rows.getInt("painel"), attribute, rows.getInt("funcao"),
                                rows.getString("rota"), rows.getInt("criterio"), rows.getString("tabela"),
                                rows.getString("nm_storage"), rows.getInt("limite"), new ArrayList<>());
                        entries.add(current);
                    }
                    String name = rows.getString("nome");
                    if (name != null) current.columns().add(new Column(name, rows.getString("tipo"),
                            rows.getInt("tamanho"), rows.getString("obrigatorio"), rows.getString("fk")));
                }
                return entries;
            }
        } catch (SQLException ex) {
            if (ex.getErrorCode() == 12545 || ex.getErrorCode() == 17868 || ex.getErrorCode() == 17002) {
                throw ORACLE_UNREACHABLE.error();
            }
            throw ORACLE_QUERY_FAILED.error();
        }
    }
}
