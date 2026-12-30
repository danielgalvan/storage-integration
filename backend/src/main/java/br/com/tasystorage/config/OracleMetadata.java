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

    public Map<String, String> validateReferences(Entry entry, Map<String, Object> values) {
        String references = """
                select c.constraint_name, k.column_name, r.owner, r.table_name, p.column_name
                from all_constraints c
                join all_cons_columns k on k.owner=c.owner and k.constraint_name=c.constraint_name
                join all_constraints r on r.owner=c.r_owner and r.constraint_name=c.r_constraint_name
                join all_cons_columns p on p.owner=r.owner and p.constraint_name=r.constraint_name and p.position=k.position
                where c.owner='TASY' and c.table_name=? and c.constraint_type='R' and c.status='ENABLED'
                order by c.constraint_name, k.position
                """;
        record Reference(String column, String owner, String table, String target) {}
        Map<String, String> errors = new LinkedHashMap<>();
        try (Connection connection = connect(); PreparedStatement query = connection.prepareStatement(references)) {
            query.setQueryTimeout(10);
            query.setString(1, entry.tableName());
            Map<String, List<Reference>> groups = new LinkedHashMap<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) groups.computeIfAbsent(rows.getString(1), ignored -> new ArrayList<>())
                        .add(new Reference(rows.getString(2), rows.getString(3), rows.getString(4), rows.getString(5)));
            }
            for (List<Reference> group : groups.values()) {
                if (group.stream().noneMatch(ref -> values.containsKey(ref.column()))) continue;
                if (group.stream().anyMatch(ref -> !values.containsKey(ref.column()))) {
                    for (Reference ref : group) errors.put(ref.column(), "Informe todos os campos da referência composta.");
                    continue;
                }
                Reference first = group.getFirst();
                String predicate = String.join(" and ", group.stream().map(ref -> quoted(ref.target()) + " = ?").toList());
                try (PreparedStatement exists = connection.prepareStatement("select 1 from " + quoted(first.owner())
                        + "." + quoted(first.table()) + " where " + predicate + " and rownum=1")) {
                    exists.setQueryTimeout(10);
                    for (int i = 0; i < group.size(); i++) exists.setObject(i + 1, values.get(group.get(i).column()));
                    try (ResultSet rows = exists.executeQuery()) {
                        if (!rows.next()) for (Reference ref : group) errors.put(ref.column(),
                                "Não existe registro correspondente em " + ref.table() + "." + ref.target() + ".");
                    }
                }
            }
            return errors;
        } catch (SQLException ex) {
            throw ORACLE_QUERY_FAILED.error();
        }
    }

    public String persistedPath(Entry entry, String fk, Object parent, long sequence) {
        String querySql = "select " + quoted(entry.attribute()) + " from TASY." + quoted(entry.tableName())
                + " where NR_SEQUENCIA=? and " + quoted(fk) + "=?";
        try (Connection connection = connect(); PreparedStatement query = connection.prepareStatement(querySql)) {
            query.setQueryTimeout(10);
            query.setLong(1, sequence);
            query.setObject(2, parent);
            try (ResultSet rows = query.executeQuery()) {
                if (!rows.next()) return null;
                String path = rows.getString(1);
                if (rows.next()) throw INVALID_STORAGE_CONTEXT.error();
                return path;
            }
        } catch (SQLException ex) {
            throw ORACLE_QUERY_FAILED.error();
        }
    }

    private static String quoted(String name) {
        if (name == null || !name.matches("[A-Z][A-Z0-9_$#]{0,127}")) throw INVALID_STORAGE_CONTEXT.error();
        return "\"" + name + "\"";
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
