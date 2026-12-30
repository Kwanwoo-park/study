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

/** One release only. Identifiers come exclusively from this frozen list, never from database metadata. */
public final class V20261230_01__retire_empty_tables extends BaseJavaMigration {
    private record Candidate(String name, String primaryKey, String columns, String parent) {}

    private static final List<Candidate> RETIRED = List.of(
            new Candidate("login_ip_attempt", "ip_address", "ip_address:varchar failed_attempts:int", ""),
            new Candidate("client_error_ip_attempt", "ip_address",
                    "ip_address:varchar last_error_at:datetime last_error_path:varchar last_error_status:int comparison_at:timestamp", ""),
            new Candidate("ip", "ip_id", "ip_id:bigint member_id:bigint ip:varchar", ""),
            new Candidate("book", "id",
                    "id:bigint bnum:varchar title:varchar author:varchar publisher:varchar bsort:varchar ssort:varchar cond:tinyint borw:tinyint", ""),
            new Candidate("book_borrow", "id", "id:bigint bnum:varchar title:varchar mid:bigint name:varchar email:varchar", ""),
            new Candidate("image_cleanup_task", "id",
                    "id:bigint image_url:varchar created_at:datetime attempt_count:int last_error:varchar", ""),
            new Candidate("diary_todo", "id", "id:bigint diary_id:bigint content:varchar completed:bit todo_order:int",
                    "diary_id>diary.id"),
            new Candidate("book_review", "book_review_id",
                    "book_review_id:bigint author_member_id:bigint book_author:varchar book_title:varchar content:text "
                            + "finished_date:date rating:int register_time:datetime review_title:varchar update_time:datetime",
                    "author_member_id>member.member_id"),
            new Candidate("game_score", "id", "id:bigint member_id:bigint game:varchar score:int", "member_id>member.member_id"),
            new Candidate("weekly_game_score", "id", "id:bigint member_id:bigint week_start:date game:varchar score:int",
                    "member_id>member.member_id")
    );

    private static final String SCHEMA = """
            SELECT COUNT(*) FROM information_schema.columns
            WHERE table_schema = DATABASE() AND (table_name, column_name) IN (
                ('member','member_id'), ('board','board_id'), ('room','id'), ('todo','id'))
            """;
    // An empty information_schema result can also mean that views or triggers are hidden.
    private static final String VISIBILITY = """
            SELECT COUNT(DISTINCT privilege_type)
            FROM (
                SELECT grantee, privilege_type FROM information_schema.user_privileges
                UNION ALL
                SELECT grantee, privilege_type FROM information_schema.schema_privileges
                WHERE table_schema = DATABASE()
            ) grants_for_schema
            WHERE grantee = CONCAT(QUOTE(SUBSTRING_INDEX(CURRENT_USER(), '@', 1)),
                                   '@', QUOTE(SUBSTRING_INDEX(CURRENT_USER(), '@', -1)))
              AND privilege_type IN ('SELECT', 'SHOW VIEW', 'TRIGGER')
            """;
    private static final String COLUMNS = """
            SELECT c.column_name, c.data_type, c.column_key
            FROM information_schema.tables t
            JOIN information_schema.columns c ON c.table_schema = t.table_schema AND c.table_name = t.table_name
            WHERE t.table_schema = DATABASE() AND CAST(t.table_name AS BINARY) = CAST(? AS BINARY)
              AND t.table_type = 'BASE TABLE' AND t.engine = 'InnoDB'
            """;
    private static final String DEPENDENCIES = """
            SELECT CASE
              WHEN @@session.foreign_key_checks <> 1 THEN 'FK_CHECKS_DISABLED'
              WHEN EXISTS (SELECT 1 FROM information_schema.key_column_usage
                           WHERE referenced_table_schema = DATABASE() AND referenced_table_name = ?)
                THEN 'REFERENCED_BY_FK'
              WHEN EXISTS (SELECT 1 FROM information_schema.key_column_usage
                           WHERE table_schema = DATABASE() AND table_name = ? AND referenced_table_name IS NOT NULL
                             AND NOT (referenced_table_schema = DATABASE() AND
                                      CONCAT(column_name, '>', referenced_table_name, '.', referenced_column_name) = ?))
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
        // Flyway's default for Java migrations is null. Include the fixed schema signatures and checks.
        return (RETIRED.toString() + SCHEMA + VISIBILITY + COLUMNS + DEPENDENCIES).hashCode();
    }

    @Override
    public boolean canExecuteInTransaction() {
        return false; // MySQL LOCK TABLES and DROP TABLE implicitly commit.
    }

    @Override
    public void migrate(Context context) throws SQLException {
        Connection db = context.getConnection();
        try (Statement sql = db.createStatement()) {
            if (number(sql, SCHEMA) != 4) throw new SQLException("Unexpected study schema. Cleanup stopped.");
            if (number(sql, VISIBILITY) != 3) {
                System.out.println("V20261230_01 SKIPPED: could not verify schema-wide SELECT, SHOW VIEW and TRIGGER grants");
                return;
            }
            long previous = number(sql, "SELECT @@session.lock_wait_timeout");
            try {
                sql.execute("SET SESSION lock_wait_timeout = " + Math.min(previous, 5));
                for (Candidate table : RETIRED) {
                    String decision = retire(db, sql, table);
                    System.out.printf("V20261230_01 %s %s%n", table.name(), decision);
                }
            } finally {
                sql.execute("SET SESSION lock_wait_timeout = " + previous);
            }
        }
    }

    private static String retire(Connection db, Statement sql, Candidate table) throws SQLException {
        // Avoid locking missing, unrelated, populated or referenced tables.
        String identifier = "`" + table.name() + "`";
        String decision = inspect(db, sql, table, identifier);
        if (!"ELIGIBLE".equals(decision)) return decision;

        // Do not rely on a snapshot taken before LOCK TABLES. A writer may have committed in between.
        sql.execute("LOCK TABLES " + identifier + " WRITE");
        try {
            decision = inspect(db, sql, table, identifier);
            if (!"ELIGIBLE".equals(decision)) return decision;
            sql.execute("DROP TABLE " + identifier);
            return "DROPPED_EMPTY";
        } finally {
            sql.execute("UNLOCK TABLES");
        }
    }

    private static String inspect(Connection db, Statement sql, Candidate table, String identifier) throws SQLException {
        Set<String> expected = new HashSet<>(List.of(table.columns().split(" ")));
        try (PreparedStatement query = db.prepareStatement(COLUMNS)) {
            query.setString(1, table.name());
            try (ResultSet columns = query.executeQuery()) {
                if (!columns.next()) return "ABSENT_OR_NOT_INNODB";
                do {
                    String name = columns.getString(1);
                    if (!expected.remove(name + ":" + columns.getString(2))
                            || table.primaryKey().equals(name) != "PRI".equals(columns.getString(3))) {
                        return "SCHEMA_CHANGED";
                    }
                } while (columns.next());
                if (!expected.isEmpty()) return "SCHEMA_CHANGED";
            }
        }
        try (PreparedStatement query = db.prepareStatement(DEPENDENCIES)) {
            query.setString(1, table.name());
            query.setString(2, table.name());
            query.setString(3, table.parent());
            query.setString(4, table.name());
            query.setString(5, table.name());
            try (ResultSet rows = query.executeQuery()) {
                rows.next();
                String result = rows.getString(1);
                if (!"ELIGIBLE".equals(result)) return result;
            }
        }
        return number(sql, "SELECT EXISTS (SELECT 1 FROM " + identifier + ")") == 0 ? "ELIGIBLE" : "HAS_ROWS";
    }

    private static long number(Statement sql, String query) throws SQLException {
        try (ResultSet result = sql.executeQuery(query)) {
            result.next();
            return result.getLong(1);
        }
    }
}
