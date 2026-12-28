package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="spring.jpa.hibernate.ddl-auto",havingValue="update")
public class ChatClientSchema implements ApplicationRunner {
    private final DataSource dataSource;

    @Override
    public void run(ApplicationArguments args) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            if ("MySQL".equals(connection.getMetaData().getDatabaseProductName()))
                ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/mysql/V20261219_01__chat_clients.sql"));
        }
    }
}
