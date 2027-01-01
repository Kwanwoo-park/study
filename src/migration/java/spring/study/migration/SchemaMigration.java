package spring.study.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

/** Explicit release step for existing MySQL installations. No Spring configuration or default database. */
public final class SchemaMigration {
    private static final Path SQL = Path.of("src/main/resources/db/mysql");

    private SchemaMigration() {}

    public static void main(String[] args) throws Exception {
        String operation = args[0];
        String url = required("STUDY_MIGRATION_URL");
        String user = required("STUDY_MIGRATION_USER");
        String password = required("STUDY_MIGRATION_PASSWORD");
        if (!url.matches("jdbc:mysql://[a-zA-Z0-9.-]+(:[0-9]+)?/[a-zA-Z0-9_-]+")) {
            throw new IllegalArgumentException("Use jdbc:mysql://host[:port]/database without credentials or options");
        }
        if (!Files.isDirectory(SQL)) throw new IllegalStateException("Missing migration directory");
        V20270101_02__drop_legacy_book_scores_and_sessions legacyCleanup =
                new V20270101_02__drop_legacy_book_scores_and_sessions();
        FluentConfiguration config = Flyway.configure()
                .dataSource(url, user, password)
                .locations("filesystem:" + SQL.toAbsolutePath())
                .javaMigrations(
                        new V20261230_01__retire_empty_tables(),
                        new V20270101_01__drop_retired_tables(),
                        legacyCleanup)
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .validateMigrationNaming(true)
                .validateOnMigrate(true)
                .ignoreMigrationPatterns(new String[0]);

        if ("migrationBaseline".equals(operation)) {
            String version = required("STUDY_BASELINE_VERSION");
            if (!version.matches("[0-9]{8}_[0-9]{2}")) throw new IllegalArgumentException("Use yyyyMMdd_NN");
            try (Stream<Path> files = Files.list(SQL)) {
                if (files.noneMatch(file -> file.getFileName().toString().startsWith("V" + version + "__"))) {
                    throw new IllegalArgumentException("No script matches the confirmed baseline version");
                }
            }
            config.baselineVersion(MigrationVersion.fromVersion(version));
        }

        Flyway flyway = config.load();
        if ("migrationInfo".equals(operation)) {
            for (MigrationInfo item : flyway.info().all()) {
                System.out.printf("%s  %s  %s%n", item.getVersion(), item.getState(), item.getDescription());
            }
            return;
        }

        // The SQL directory contains incremental changes, not a complete schema for an empty database.
        HashSet<String> tables = new HashSet<>();
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SHOW TABLES")) {
            while (rows.next()) tables.add(rows.getString(1));
        }
        if (!tables.containsAll(Set.of("member", "board", "room", "todo"))) {
            throw new IllegalStateException("Expected an existing study database. A blank database is unsupported.");
        }
        boolean hasHistory = tables.contains("flyway_schema_history");
        if ("migrationBaseline".equals(operation)) {
            if (hasHistory) throw new IllegalStateException("History already exists. Do not repeat the baseline.");
            flyway.baseline();
            return;
        }
        if (!hasHistory || flyway.info().current() == null) {
            throw new IllegalStateException("Confirm the last applied SQL and run migrationBaseline first.");
        }
        switch (operation) {
            case "migrateDatabase" -> {
                for (MigrationInfo pending : flyway.info().pending()) {
                    if (legacyCleanup.getVersion().equals(pending.getVersion())) {
                        try (Connection connection = DriverManager.getConnection(url, user, password)) {
                            V20270101_02__drop_legacy_book_scores_and_sessions.preflight(connection);
                        }
                    }
                }
                flyway.migrate();
            }
            case "validateMigrations" -> {
                flyway.validate();
                if (flyway.info().pending().length != 0) throw new IllegalStateException("Pending migrations");
            }
            default -> throw new IllegalArgumentException("Unknown migration operation");
        }
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Set " + key);
        return value;
    }
}
