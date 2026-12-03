package spring.study.common.config;

import org.hibernate.cfg.JdbcSettings;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.dialect.MySQLDialect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.jpa.autoconfigure.JpaProperties;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JpaBatchConfigTest {
    private static final String LEGACY_MYSQL_DIALECT = "org.hibernate.dialect.MySQL8Dialect";

    private final JpaBatchConfig config = new JpaBatchConfig(100);
    private final JpaProperties jpaProperties = new JpaProperties();

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void acceptsTheLegacyMySqlDialectInEitherJpaSetting(boolean useHibernateProperty) {
        Map<String, Object> properties = new HashMap<>();
        if (useHibernateProperty) {
            properties.put(JdbcSettings.DIALECT, LEGACY_MYSQL_DIALECT);
        } else {
            jpaProperties.setDatabasePlatform(LEGACY_MYSQL_DIALECT);
        }

        config.hibernateBatchPropertiesCustomizer(jpaProperties).customize(properties);

        assertThat(properties).containsEntry(JdbcSettings.DIALECT, MySQLDialect.class.getName());
    }

    @Test
    void explicitHibernateDialectTakesPrecedenceOverTheLegacyDatabasePlatform() {
        jpaProperties.setDatabasePlatform(LEGACY_MYSQL_DIALECT);
        Map<String, Object> properties = new HashMap<>();
        properties.put(JdbcSettings.DIALECT, H2Dialect.class.getName());

        config.hibernateBatchPropertiesCustomizer(jpaProperties).customize(properties);

        assertThat(properties).containsEntry(JdbcSettings.DIALECT, H2Dialect.class.getName());
    }
}
