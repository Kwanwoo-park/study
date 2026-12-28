package spring.study.common.component;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

@Component
public class SchemaVersion implements ApplicationRunner {
    private final DataSource dataSource;
    private volatile String current = "Flyway 기록 없음";

    public SchemaVersion(DataSource dataSource) { this.dataSource = dataSource; }
    public String current() { return current; }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection db = dataSource.getConnection()) {
            if (!"MySQL".equals(db.getMetaData().getDatabaseProductName())) return;
            try (ResultSet tables = db.getMetaData().getTables(db.getCatalog(), null, "flyway_schema_history", null)) {
                if (!tables.next()) return;
            }
            try (Statement st = db.createStatement();
                 ResultSet rows = st.executeQuery(
                    "select version from flyway_schema_history where success = 1 and version is not null order by installed_rank desc limit 1")) {
                if (rows.next()) current = rows.getString(1);
            }
        } catch (SQLException unavailable) {
            current = "버전 조회 불가";
        }
    }
}
