package spring.study.integration;

import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import spring.study.recommendation.config.RecommendationSchema;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("infrastructure")
class MySqlSchemaIntegrationTest {
    @Test
    void retiredReviewsKeepExistingRowsUntilTheirAuthorLeaves() throws Exception {
        withSchema(connection -> {
            EncodedResource migration = script("V20261222_02__retire_book_reviews.sql");
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("CREATE TABLE book_review (author_member_id BIGINT NOT NULL, " +
                        "CONSTRAINT fk_old_author FOREIGN KEY (author_member_id) REFERENCES member(member_id))");
                sql.execute("INSERT INTO member VALUES (1), (2)");
                sql.execute("INSERT INTO book_review VALUES (1), (2)");

                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT COUNT(*) FROM book_review")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isEqualTo(2);
                }
                sql.execute("DELETE FROM member WHERE member_id = 1");
                try (ResultSet rows = sql.executeQuery("SELECT author_member_id FROM book_review")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getLong(1)).isEqualTo(2);
                    assertThat(rows.next()).isFalse();
                }
            }
        });
    }

    @Test
    void boardReactionsKeepOneChoicePerMemberAndLeaveChatAlone() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE board (board_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE favorite (id BIGINT AUTO_INCREMENT PRIMARY KEY, `member` BIGINT, board BIGINT, UNIQUE (`member`, board))");
                sql.execute("CREATE TABLE member_mark (owner_id BIGINT, kind VARCHAR(30), target_key VARCHAR(160), label VARCHAR(500)) CHARSET=utf8mb4");
                sql.execute("INSERT INTO member VALUES (1), (2), (3), (4)");
                sql.execute("INSERT INTO board VALUES (42)");
                sql.execute("INSERT INTO favorite (`member`, board) VALUES (1,42), (2,42)");
                sql.execute("""
                        INSERT INTO member_mark VALUES
                            (1,'CHAT_EMOJI','42','👍'), (2,'BOARD_EMOJI','42','👏'), (3,'BOARD_EMOJI','42','😂'),
                            (4,'BOARD_EMOJI','42','invalid'), (4,'BOARD_EMOJI','99','❤️')
                        """);

                EncodedResource migration = script("V20261222_01__board_reactions.sql");
                ScriptUtils.executeSqlScript(connection, migration);

                try (ResultSet rows = sql.executeQuery("SELECT GROUP_CONCAT(CONCAT(`member`, emoji) ORDER BY `member`) FROM favorite")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("1❤️,2👏,3😂");
                }
                try (ResultSet rows = sql.executeQuery("SELECT label FROM member_mark WHERE kind = 'CHAT_EMOJI'")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("👍");
                }
                assertThatThrownBy(() -> sql.execute("INSERT INTO favorite (`member`, board) VALUES (3,42)"))
                        .isInstanceOf(SQLIntegrityConstraintViolationException.class);
            }
        });
    }

    @Test
    void supportAndExpensesPreserveLedgerAndEnforceUniqueRequests() throws Exception {
        withSchema(connection -> {
            EncodedResource migration = script("V20261221_04__support_and_expenses.sql");
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE account_transaction (id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE room (id BIGINT PRIMARY KEY)");
                sql.execute("INSERT INTO member VALUES (1),(2),(3)");
                sql.execute("INSERT INTO room VALUES (10)");
                sql.execute("INSERT INTO account_transaction VALUES (4),(5),(6)");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO support_payment (transaction_id,sender_id,recipient_id,request_key,message) VALUES (4,1,2,'a','고마워요')");
                sql.execute("INSERT INTO split_bill (id,room_id,owner_id,request_key,title,total,headcount,payout_account,created_at) " +
                        "VALUES (7,10,1,'b','모임',1001,2,'000',now())");
                sql.execute("INSERT INTO split_share (bill_id,member_id,transaction_id) VALUES (7,3,5)");
                ScriptUtils.executeSqlScript(connection, migration);
                assertThatThrownBy(() -> sql.execute("INSERT INTO support_payment (transaction_id,sender_id,recipient_id,request_key,message) VALUES (6,1,2,'a','재시도')"))
                        .isInstanceOf(SQLIntegrityConstraintViolationException.class);
                assertThatThrownBy(() -> sql.execute("INSERT INTO split_share (bill_id,member_id) VALUES (7,3)"))
                        .isInstanceOf(SQLIntegrityConstraintViolationException.class);
                sql.execute("DELETE FROM member WHERE member_id=3");
                try (ResultSet rows = sql.executeQuery("SELECT member_id,transaction_id FROM split_share")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getObject(1)).isNull();
                    assertThat(rows.getLong(2)).isEqualTo(5L);
                }
                sql.execute("DELETE FROM room");
                sql.execute("DELETE FROM member WHERE member_id=2");
                try (ResultSet rows = sql.executeQuery(
                        "SELECT (SELECT count(*) FROM split_share), (SELECT count(*) FROM support_payment), "
                                + "count(*) FROM account_transaction")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getLong(1)).isZero();
                    assertThat(rows.getLong(2)).isZero();
                    assertThat(rows.getLong(3)).isEqualTo(3L);
                }
            }
        });
    }

    @Test
    void paidPostsKeepOldPostsFreeAndRetainLedgerAfterRemoval() throws Exception {
        withSchema(connection -> {
            EncodedResource migration = script("V20261221_01__board_payments.sql");
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE board (board_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE board_img (id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE account_transaction (id BIGINT PRIMARY KEY)");
                sql.execute("INSERT INTO board VALUES (1)");
                sql.execute("INSERT INTO member VALUES (2)");
                sql.execute("INSERT INTO account_transaction VALUES (3),(4)");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO board_purchase(transaction_id, buyer_id, board_id) VALUES (3,2,1)");
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT price, preview, payout_account FROM board WHERE board_id=1")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getLong(1)).isZero();
                    assertThat(rows.getString(2)).isNull();
                    assertThat(rows.getString(3)).isNull();
                }
                assertThatThrownBy(() -> sql.execute("INSERT INTO board_purchase(transaction_id, buyer_id, board_id) VALUES (4,2,1)"))
                        .isInstanceOf(SQLIntegrityConstraintViolationException.class);
                sql.execute("DELETE FROM board WHERE board_id=1");
                try (ResultSet rows = sql.executeQuery("SELECT (SELECT count(*) FROM board_purchase), count(*) FROM account_transaction")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isZero();
                    assertThat(rows.getInt(2)).isEqualTo(2);
                }
            }
        });
    }

    @Test
    void decisionAuditKeepsOldAttemptsAndIncidentsAcrossReapplication() throws Exception {
        withSchema(connection -> {
            EncodedResource migration = script("V20261216_03__ip_decision_audit.sql");
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE client_error_ip_attempt (ip_address VARCHAR(45) PRIMARY KEY, last_error_at TIMESTAMP(6))");
                sql.execute("CREATE TABLE system_incident (id BIGINT PRIMARY KEY, error_message VARCHAR(1000))");
                sql.execute("INSERT INTO client_error_ip_attempt VALUES ('192.0.2.1', '2026-12-16 12:00:00')");
                sql.execute("INSERT INTO system_incident VALUES (1, 'Not Found')");
                ScriptUtils.executeSqlScript(connection, migration);
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT last_error_at, comparison_at FROM client_error_ip_attempt")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).startsWith("2026-12-16 12:00:00");
                    assertThat(rows.getString(2)).isNull();
                }
                try (ResultSet rows = sql.executeQuery("SELECT error_message, block_decision FROM system_incident")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo("Not Found");
                    assertThat(rows.getString(2)).isNull();
                }
            }
        });
    }

    @Test
    void freshHibernateSchemaAcceptsTheReleaseMigration() throws Exception {
        withSchema(connection -> {
            ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new org.springframework.core.type.filter.AnnotationTypeFilter(jakarta.persistence.Entity.class));
            StandardServiceRegistry registry = new org.hibernate.boot.registry.StandardServiceRegistryBuilder()
                    .applySetting("hibernate.connection.datasource", new SingleConnectionDataSource(connection, true))
                    .applySetting("hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl")
                    .applySetting("hibernate.hbm2ddl.auto", "create-only")
                    .applySetting("hibernate.hbm2ddl.halt_on_error", "true")
                    .build();
            try {
                MetadataSources sources = new MetadataSources(registry);
                for (BeanDefinition entity : scanner.findCandidateComponents("spring.study")) {
                    sources.addAnnotatedClass(Class.forName(entity.getBeanClassName()));
                }
                try (SessionFactory factory = sources.buildMetadata().buildSessionFactory()) {
                    assertThat(factory.isOpen()).isTrue();
                    // Hibernate no longer creates the legacy table needed by both December 16 migrations.
                    ScriptUtils.executeSqlScript(connection,
                            script("V20261206_01__client_error_ip_attempts.sql"));
                    EncodedResource migration = script("V20261216_02__reliability_and_features.sql");
                    ScriptUtils.executeSqlScript(connection, migration);
                    ScriptUtils.executeSqlScript(connection, script("V20261216_03__ip_decision_audit.sql"));
                    ScriptUtils.executeSqlScript(connection, script("V20261221_01__board_payments.sql"));
                    ScriptUtils.executeSqlScript(connection, script("V20261221_04__support_and_expenses.sql"));
                    try (Statement statement = connection.createStatement();
                         ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE "
                                 + "table_schema = DATABASE() AND table_name IN ('image_deletion','memo_revision',"
                                 + "'saved_video','bug_progress','roof_record','roof_preset')")) {
                        assertThat(rows.next()).isTrue();
                        assertThat(rows.getInt(1)).isEqualTo(6);
                    }
                }
            } finally {
                org.hibernate.boot.registry.StandardServiceRegistryBuilder.destroy(registry);
            }
        });
    }

    @Test
    void videoListUpgradePreservesLegacyRowAndAllowsManyVideos() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                ScriptUtils.executeSqlScript(connection, script("V20261215_01__recommended_video.sql"));
                sql.execute("INSERT INTO recommended_video (id, url) VALUES (1, 'https://example.test/original.mp4')");
                EncodedResource migration = script("V20261215_02__recommended_video_list.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO recommended_video (url, title, thumbnail) VALUES "
                        + "('https://vimeo.com/12345', '추가 영상', 'https://example.test/a.jpg')");
                sql.execute("UPDATE recommended_video SET view_count = view_count + 1 WHERE id = 2");
                ScriptUtils.executeSqlScript(connection, migration);
                EncodedResource durations = script("V20261217_02__recommended_video_duration.sql");
                ScriptUtils.executeSqlScript(connection, durations);
                sql.execute("UPDATE recommended_video SET duration_seconds = 3723 WHERE id = 2");
                ScriptUtils.executeSqlScript(connection, durations);
                try (ResultSet rows = sql.executeQuery("SELECT * FROM recommended_video ORDER BY id")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt("id")).isOne();
                    assertThat(rows.getString("url")).isEqualTo("https://example.test/original.mp4");
                    assertThat(rows.getLong("view_count")).isZero();
                    assertThat(rows.getObject("duration_seconds")).isNull();
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt("id")).isEqualTo(2);
                    assertThat(rows.getString("title")).isEqualTo("추가 영상");
                    assertThat(rows.getLong("view_count")).isOne();
                    assertThat(rows.getInt("duration_seconds")).isEqualTo(3723);
                    assertThat(rows.getString("thumbnail")).isEqualTo("https://example.test/a.jpg");
                    assertThat(rows.next()).isFalse();
                }
            }
        });
    }

    @Test
    void hibernateUpdateAlsoUpgradesTheOldNonGeneratedIdWithoutACheckConstraint() throws Exception {
        withSchema(connection -> {
            RecommendationSchema upgrade = new RecommendationSchema(new SingleConnectionDataSource(connection, true));
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE recommended_video (id INT PRIMARY KEY, url VARCHAR(2048) NOT NULL, "
                        + "title VARCHAR(120), thumbnail VARCHAR(2048))");
                sql.execute("INSERT INTO recommended_video (id, url) VALUES (1, 'https://vimeo.com/12345')");
                upgrade.run(null);
                upgrade.run(null);
                sql.execute("INSERT INTO recommended_video (url) VALUES ('https://example.test/new.webm')");
                try (ResultSet rows = sql.executeQuery("SELECT count(*) FROM recommended_video")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isEqualTo(2);
                }
            }
        });
    }

    @Test
    void recommendationMigrationKeepsTheCurrentVideoAndRestrictsTheSlot() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                EncodedResource migration = script("V20261215_01__recommended_video.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO recommended_video (id, url) VALUES (1, 'https://example.test/clip.mp4')");
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT url FROM recommended_video")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("url")).isEqualTo("https://example.test/clip.mp4");
                    assertThat(rows.next()).isFalse();
                }
                assertThatThrownBy(() -> sql.execute(
                        "INSERT INTO recommended_video (id, url) VALUES (2, 'https://example.test/other.mp4')"))
                        .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("ck_recommended_video_slot");
            }
        });
    }

    @Test
    void migrationKeepsLegacyRoomAndCanBeAppliedAgain() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE room (id BIGINT PRIMARY KEY, name VARCHAR(255) NOT NULL)");
                sql.execute("INSERT INTO room VALUES (1, 'existing room')");
                EncodedResource migration = script("V20261123_01__chat_access_and_image_upload.sql");

                ScriptUtils.executeSqlScript(connection, migration);
                ScriptUtils.executeSqlScript(connection, migration);

                try (ResultSet room = sql.executeQuery("SELECT name, direct_room FROM room WHERE id = 1")) {
                    assertThat(room.next()).isTrue();
                    assertThat(room.getString("name")).isEqualTo("existing room");
                    assertThat(room.getObject("direct_room")).isNull();
                }
                sql.execute("INSERT INTO chat_image_upload VALUES ('upload', 7, 1, 'READY', CURRENT_TIMESTAMP(6))");
                try (ResultSet history = sql.executeQuery("SELECT version FROM study_schema_migration")) {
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
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                sql.execute("CREATE TABLE todo (id BIGINT PRIMARY KEY, content VARCHAR(255))");
                sql.execute("INSERT INTO member VALUES (1)");
                sql.execute("INSERT INTO todo VALUES (1, '기존 할 일')");
                EncodedResource migration = script("V20261212_03__recurring_todos.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO todo_series (id, member_id, content, frequency) VALUES (8, 1, '읽기', 'WEEKLY')");
                sql.execute("INSERT INTO todo VALUES (2, '읽기', 8, '2026-12-13')");
                assertThatThrownBy(() -> sql.execute("INSERT INTO todo VALUES (3, '중복', 8, '2026-12-13')"))
                        .isInstanceOf(SQLIntegrityConstraintViolationException.class);
                sql.execute("DELETE FROM member WHERE member_id = 1");
                try (ResultSet rows = sql.executeQuery("SELECT content, series_id, scheduled_for FROM todo ORDER BY id")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("content")).isEqualTo("기존 할 일");
                    assertThat(rows.getObject("series_id")).isNull();
                    assertThat(rows.getObject("scheduled_for")).isNull();
                    assertThat(rows.next()).isFalse();
                }
            }
        });
    }

    @Test
    void todoStartDateMigrationPreservesExistingDeadlinesAndPeriodsOnRerun() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE todo (id BIGINT PRIMARY KEY, due_date DATE)");
                sql.execute("INSERT INTO todo VALUES (1, '2028-02-29')");
                EncodedResource migration = script("V20261225_04__todo_start_date.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("INSERT INTO todo (id, start_date, due_date) VALUES (2, '2028-02-28', '2028-03-01')");
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT start_date, due_date FROM todo ORDER BY id")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getObject("start_date")).isNull();
                    assertThat(rows.getString("due_date")).isEqualTo("2028-02-29");
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("start_date")).isEqualTo("2028-02-28");
                    assertThat(rows.getString("due_date")).isEqualTo("2028-03-01");
                }
            }
        });
    }

    @Test
    void avatarColorMigrationPreservesPresetsAndExistingCustomColors() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE playground_avatar (member_id BIGINT PRIMARY KEY, top_style INT, hair_rgb INT)");
                sql.execute("INSERT INTO playground_avatar VALUES (1, 4, 0), (2, 1, NULL)");
                EncodedResource migration = script("V20261216_01__playground_avatar_colors.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("UPDATE playground_avatar SET top_rgb = 16777215 WHERE member_id = 1");
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT * FROM playground_avatar ORDER BY member_id")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt("top_style")).isEqualTo(4);
                    assertThat(rows.getObject("hair_rgb")).isEqualTo(0);
                    assertThat(rows.getInt("top_rgb")).isEqualTo(0xffffff);
                    assertThat(rows.next()).isTrue();
                    for (String column : new String[]{"skin_rgb", "hair_rgb", "top_rgb", "bottom_rgb", "shoes_rgb"}) {
                        assertThat(rows.getObject(column)).isNull();
                    }
                }
            }
        });
    }

    @Test
    void avatarElementMigrationPreservesExistingAvatarsAndAssignedElements() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE playground_avatar (member_id BIGINT PRIMARY KEY, character_name VARCHAR(48))");
                sql.execute("INSERT INTO playground_avatar VALUES (1, '하늘'), (2, '바다')");
                EncodedResource migration = script("V20261214_02__playground_battle_element.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("UPDATE playground_avatar SET battle_element = 'ELECTRIC' WHERE member_id = 1");
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT * FROM playground_avatar ORDER BY member_id")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("character_name")).isEqualTo("하늘");
                    assertThat(rows.getString("battle_element")).isEqualTo("ELECTRIC");
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("battle_element")).isNull();
                }
            }
        });
    }

    @Test
    void bugReportsSupportUnicodeAndAreRemovedWithTheReporter() throws Exception {
        withSchema(connection -> {
            try (Statement sql = connection.createStatement()) {
                sql.execute("CREATE TABLE member (member_id BIGINT PRIMARY KEY)");
                sql.execute("INSERT INTO member VALUES (1)");
                EncodedResource migration = script("V20261214_01__bug_reports.sql");
                ScriptUtils.executeSqlScript(connection, migration);
                sql.execute("""
                        INSERT INTO bug_report (reporter_id, title, description, register_time, update_time)
                        VALUES (1, '사진', '📷 전송 실패', NOW(), NOW())
                        """);
                ScriptUtils.executeSqlScript(connection, migration);
                try (ResultSet rows = sql.executeQuery("SELECT description FROM bug_report")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("description")).isEqualTo("📷 전송 실패");
                }
                sql.execute("DELETE FROM member WHERE member_id = 1");
                try (ResultSet rows = sql.executeQuery("SELECT id FROM bug_report")) {
                    assertThat(rows.next()).isFalse();
                }
            }
        });
    }

    @FunctionalInterface
    private interface SchemaCheck {
        void run(Connection connection) throws Exception;
    }

    private static EncodedResource script(String name) {
        return new EncodedResource(new ClassPathResource("db/mysql/" + name), StandardCharsets.UTF_8);
    }

    private static void withSchema(SchemaCheck check) throws Exception {
        String url = Objects.requireNonNull(System.getenv("STUDY_TEST_MYSQL_URL"), "Set STUDY_TEST_MYSQL_URL to a test MySQL server");
        String user = System.getenv().getOrDefault("STUDY_TEST_MYSQL_USER", "root");
        String password = System.getenv().getOrDefault("STUDY_TEST_MYSQL_PASSWORD", "");
        String schema = "study_integration_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement admin = connection.createStatement()) {
            admin.execute("CREATE DATABASE " + schema);
            try {
                connection.setCatalog(schema);
                check.run(connection);
            } finally {
                try (Statement cleanup = connection.createStatement()) {
                    cleanup.execute("DROP DATABASE " + schema);
                }
            }
        }
    }
}
