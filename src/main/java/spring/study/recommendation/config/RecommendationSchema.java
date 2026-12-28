package spring.study.recommendation.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "spring.jpa.hibernate.ddl-auto", havingValue = "update")
public class RecommendationSchema implements ApplicationRunner {
    private final DataSource dataSource;

    // Hibernate adds columns on update, but leaves an existing non-generated primary key as is.
    @Override
    public void run(ApplicationArguments args) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            if (!"MySQL".equals(connection.getMetaData().getDatabaseProductName())) return;
            if (usesFixedId(connection)) {
                ScriptUtils.executeSqlScript(connection, new ClassPathResource(
                        "db/mysql/V20261215_02__recommended_video_list.sql"));
            }
        }
    }

    private boolean usesFixedId(Connection connection) throws SQLException {
        try (Statement query = connection.createStatement();
             ResultSet rows = query.executeQuery("SELECT id FROM recommended_video WHERE 1 = 0")) {
            return !rows.getMetaData().isAutoIncrement(1);
        }
    }
}
