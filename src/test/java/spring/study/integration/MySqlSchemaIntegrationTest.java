package spring.study.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("infrastructure")
class MySqlSchemaIntegrationTest {
    @Test
    void migrationKeepsLegacyRoomAndCanBeAppliedAgain() throws Exception {
        withSchema(connection -> {
            try (var sql = connection.createStatement()) {
                sql.execute("CREATE TABLE room (id BIGINT PRIMARY KEY, name VARCHAR(255) NOT NULL)");
                sql.execute("INSERT INTO room VALUES (1, 'existing room')");
                var migration = new ClassPathResource("db/mysql/V20261123_01__chat_access_and_image_upload.sql");

                ScriptUtils.executeSqlScript(connection, migration);
                ScriptUtils.executeSqlScript(connection, migration);

                try (var room = sql.executeQuery("SELECT name, direct_room FROM room WHERE id = 1")) {
                    assertThat(room.next()).isTrue();
                    assertThat(room.getString("name")).isEqualTo("existing room");
                    assertThat(room.getObject("direct_room")).isNull();
                }
                sql.execute("INSERT INTO chat_image_upload VALUES ('upload', 7, 1, 'READY', CURRENT_TIMESTAMP(6))");
                try (var history = sql.executeQuery("SELECT version FROM study_schema_migration")) {
                    assertThat(history.next()).isTrue();
                    assertThat(history.getString(1)).isEqualTo("20261123_01");
                    assertThat(history.next()).isFalse();
                }
            }
        });
    }

    @Test
    void recurringTodoMigrationPreservesExistingRowsAndGuardsEachOccurrence() throws Exception {
        withSchema(connection -> {
            try (var sql = connection.createStatement()) {
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE todo (id BIGINT PRIMARY KEY, content VARCHAR(255))");
                sql.execute("INSERT INTO member VALUES (1)");
                sql.execute("INSERT INTO todo VALUES (1, '기존 할 일')");
                var migration = new ClassPathResource("db/mysql/V20261212_03__recurring_todos.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO todo_series (id, member_id, content, frequency) VALUES (8, 1, '읽기', 'WEEKLY')");
                sql.execute("INSERT INTO todo VALUES (2, '읽기', 8, '2026-12-13')");
                assertThatThrownBy(() -> sql.execute("INSERT INTO todo VALUES (3, '중복', 8, '2026-12-13')"))
                        .isInstanceOf(SQLIntegrityConstraintViolationException.class);
                sql.execute("DELETE FROM member WHERE member_id = 1");
                try (var rows = sql.executeQuery("SELECT content, series_id, scheduled_for FROM todo ORDER BY id")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("content")).isEqualTo("기존 할 일");
                    assertThat(rows.getObject("series_id")).isNull();
                    assertThat(rows.getObject("scheduled_for")).isNull();
                    assertThat(rows.next()).isFalse();
                }
            }
        });
    }

    @FunctionalInterface
    private interface SchemaCheck {
        void run(Connection connection) throws Exception;
    }

    private static void withSchema(SchemaCheck check) throws Exception {
        String url = Objects.requireNonNull(System.getenv("STUDY_TEST_MYSQL_URL"), "Set STUDY_TEST_MYSQL_URL to a test MySQL server");
        String user = System.getenv().getOrDefault("STUDY_TEST_MYSQL_USER", "root");
        String password = System.getenv().getOrDefault("STUDY_TEST_MYSQL_PASSWORD", "");
        String schema = "study_integration_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(url, user, password);
             var admin = connection.createStatement()) {
            admin.execute("CREATE DATABASE " + schema);
            try {
                connection.setCatalog(schema);
                check.run(connection);
            } finally {
                try (var cleanup = connection.createStatement()) {
                    cleanup.execute("DROP DATABASE " + schema);
                }
            }
        }
    }
}
