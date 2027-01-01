package spring.study.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Only the legacy MySQL layouts missed by V20270101_01, plus the retired JDBC session store. */
public final class V20270101_02__drop_legacy_book_scores_and_sessions extends BaseJavaMigration {
    private record Table(String name, String columns, String allowedReference) {
        String quoted() {
            return "`" + name + "`";
        }
    }

    private static final String GAME = "game:enum('PAIRS','SEQUENCE','SYMBOLS')";
    private static final String SESSION_FK = "SPRING_SESSION_ATTRIBUTES.SESSION_PRIMARY_ID>SPRING_SESSION.PRIMARY_ID";
    // A group is checked, locked and dropped as a unit, child first. Only these literals reach DDL.
    private static final List<List<Table>> GROUPS = List.of(
            List.of(new Table("book", "id:bigint:PK author:varchar(255) bnum:varchar(255) borw:smallint "
                    + "bsort:varchar(255) cond:smallint publisher:varchar(255) ssort:varchar(255) title:varchar(255)", "")),
            List.of(new Table("game_score", "id:bigint:PK member_id:bigint score:int " + GAME,
                    "game_score.member_id>member.member_id")),
            List.of(new Table("weekly_game_score", "id:bigint:PK member_id:bigint week_start:date score:int " + GAME,
                    "weekly_game_score.member_id>member.member_id")),
            List.of(new Table("SPRING_SESSION_ATTRIBUTES",
                            "SESSION_PRIMARY_ID:char(36):PK ATTRIBUTE_NAME:varchar(200):PK ATTRIBUTE_BYTES:blob", SESSION_FK),
                    new Table("SPRING_SESSION", "PRIMARY_ID:char(36):PK SESSION_ID:char(36) CREATION_TIME:bigint "
                            + "LAST_ACCESS_TIME:bigint MAX_INACTIVE_INTERVAL:int EXPIRY_TIME:bigint PRINCIPAL_NAME:varchar(100)",
                            SESSION_FK))
    );

    private static final String SCHEMA = """
            SELECT COUNT(*) FROM information_schema.columns
            WHERE table_schema = DATABASE() AND (table_name, column_name) IN (
                ('member','member_id'), ('board','board_id'), ('room','id'), ('todo','id'))
            """;
    private static final String PRIVILEGES = """
            SELECT DISTINCT privilege_type FROM (
                SELECT grantee, privilege_type FROM information_schema.user_privileges
                UNION ALL
                SELECT grantee, privilege_type FROM information_schema.schema_privileges
                WHERE table_schema = DATABASE()
            ) grants_for_schema
            WHERE grantee = CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(), '@', 1)),
                                   '@', QUOTE(SUBSTRING_INDEX(CURRENT_USER(), '@', -1)))
            """;
    private static final String COLUMNS = """
            SELECT c.column_name, c.column_type, c.column_key
            FROM information_schema.tables t
            JOIN information_schema.columns c ON c.table_schema = t.table_schema AND c.table_name = t.table_name
            WHERE t.table_schema = DATABASE() AND CAST(t.table_name AS BINARY) = CAST(? AS BINARY)
              AND t.table_type = 'BASE TABLE' AND t.engine = 'InnoDB'
            """;
    private static final String DEPENDENCIES = """
            SELECT CASE
              WHEN EXISTS (SELECT 1 FROM information_schema.key_column_usage
                           WHERE referenced_table_name IS NOT NULL
                             AND ((table_schema = DATABASE() AND table_name = ?)
                               OR (referenced_table_schema = DATABASE() AND referenced_table_name = ?))
                             AND NOT (table_schema = DATABASE() AND referenced_table_schema = DATABASE()
                               AND CAST(CONCAT(table_name, '.', column_name, '>', referenced_table_name, '.',
                                               referenced_column_name) AS BINARY) = CAST(? AS BINARY)))
                THEN 'UNEXPECTED_FK'
              WHEN EXISTS (SELECT 1 FROM information_schema.view_table_usage
                           WHERE table_schema = DATABASE() AND table_name = ?)
                THEN 'REFERENCED_BY_VIEW'
              WHEN EXISTS (SELECT 1 FROM information_schema.triggers
                           WHERE event_object_schema = DATABASE() AND event_object_table = ?)
                THEN 'HAS_TRIGGER'
              ELSE 'ELIGIBLE'
            END
            """;

    @Override
    public Integer getChecksum() {
        return (GROUPS.toString() + SCHEMA + PRIVILEGES + COLUMNS + DEPENDENCIES).hashCode();
    }

    @Override
    public boolean canExecuteInTransaction() {
        return false;
    }

    // Run before Flyway records anything, so a missing grant can be fixed without repairing history.
    static void preflight(Connection db) throws SQLException {
        try (Statement sql = db.createStatement()) {
            if (number(sql, SCHEMA) != 4) throw new SQLException("Unexpected study schema. Cleanup stopped.");
            if (number(sql, "SELECT @@session.foreign_key_checks") != 1) {
                throw new SQLException("V20270101_02 requires foreign_key_checks=1");
            }
            List<String> required = List.of("SELECT", "SHOW VIEW", "TRIGGER", "LOCK TABLES", "DROP");
            Set<String> granted = new HashSet<>();
            try (ResultSet rows = sql.executeQuery(PRIVILEGES)) {
                while (rows.next()) granted.add(rows.getString(1));
            }
            if (granted.containsAll(required)) return;
            for (List<Table> group : GROUPS) {
                if ("ELIGIBLE".equals(checkColumns(db, group))) {
                    throw new SQLException("V20270101_02 cannot verify direct schema privileges: "
                            + required.stream().filter(p -> !granted.contains(p)).collect(Collectors.joining(", ")));
                }
            }
        }
    }

    @Override
    public void migrate(Context context) throws SQLException {
        Connection db = context.getConnection();
        preflight(db);
        try (Statement sql = db.createStatement()) {
            long previous = number(sql, "SELECT @@session.lock_wait_timeout");
            try {
                sql.execute("SET SESSION lock_wait_timeout = " + Math.min(previous, 5));
                for (List<Table> group : GROUPS) {
                    String names = group.stream().map(Table::quoted).collect(Collectors.joining(", "));
                    String result = retire(db, sql, group, names);
                    System.out.printf("V20270101_02 %s %s%n", names, result);
                }
            } finally {
                sql.execute("SET SESSION lock_wait_timeout = " + previous);
            }
        }
    }

    private static String retire(Connection db, Statement sql, List<Table> group, String names) throws SQLException {
        String decision = inspect(db, group);
        if (!"ELIGIBLE".equals(decision)) return decision;
        String locks = group.stream().map(table -> table.quoted() + " WRITE").collect(Collectors.joining(", "));
        sql.execute("LOCK TABLES " + locks);
        try {
            decision = inspect(db, group);
            if (!"ELIGIBLE".equals(decision)) return decision;
            sql.execute("DROP TABLE " + names);
            return "DROPPED";
        } finally {
            sql.execute("UNLOCK TABLES");
        }
    }

    private static String inspect(Connection db, List<Table> group) throws SQLException {
        String decision = checkColumns(db, group);
        if (!"ELIGIBLE".equals(decision)) return decision;
        try (PreparedStatement query = db.prepareStatement(DEPENDENCIES)) {
            for (Table table : group) {
                query.setString(1, table.name());
                query.setString(2, table.name());
                query.setString(3, table.allowedReference());
                query.setString(4, table.name());
                query.setString(5, table.name());
                try (ResultSet rows = query.executeQuery()) {
                    rows.next();
                    String result = rows.getString(1);
                    if (!"ELIGIBLE".equals(result)) return result + " " + table.name();
                }
            }
        }
        return "ELIGIBLE";
    }

    private static String checkColumns(Connection db, List<Table> group) throws SQLException {
        try (PreparedStatement query = db.prepareStatement(COLUMNS)) {
            for (Table table : group) {
                query.setString(1, table.name());
                Set<String> actual = new HashSet<>();
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        String key = "PRI".equals(rows.getString(3)) ? ":PK" : "";
                        actual.add(rows.getString(1) + ":" + rows.getString(2) + key);
                    }
                }
                if (actual.isEmpty()) return "ABSENT_OR_NOT_INNODB " + table.name();
                if (!actual.equals(Set.of(table.columns().split(" ")))) return "SCHEMA_CHANGED " + table.name();
            }
        }
        return "ELIGIBLE";
    }

    private static long number(Statement sql, String query) throws SQLException {
        try (ResultSet rows = sql.executeQuery(query)) {
            rows.next();
            return rows.getLong(1);
        }
    }
}
