package spring.study.common.config;

import com.zaxxer.hikari.HikariDataSource;
import org.hibernate.cfg.JdbcSettings;
import org.hibernate.dialect.MySQLDialect;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.jpa.autoconfigure.JpaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JpaBatchConfig {
    private static final String LEGACY_MYSQL_DIALECT = "org.hibernate.dialect.MySQL8Dialect";

    private final int chatBatchSize;

    public JpaBatchConfig(@Value("${spring.jpa.properties.hibernate.jdbc.batch_size}") int chatBatchSize) {
        this.chatBatchSize = chatBatchSize;
    }

    @Bean
    public HibernatePropertiesCustomizer hibernateBatchPropertiesCustomizer(JpaProperties jpaProperties) {
        return properties -> {
            Object dialect = properties.getOrDefault(JdbcSettings.DIALECT, jpaProperties.getDatabasePlatform());
            if (LEGACY_MYSQL_DIALECT.equals(dialect)) {
                properties.put(JdbcSettings.DIALECT, MySQLDialect.class.getName());
            }
            properties.put("hibernate.jdbc.batch_size", chatBatchSize);
            properties.put("hibernate.order_inserts", true);
            properties.put("hibernate.order_updates", true);
        };
    }

    @Bean
    public static BeanPostProcessor mysqlBatchStatementRewriter() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof HikariDataSource dataSource) {
                    dataSource.addDataSourceProperty("rewriteBatchedStatements", true);
                }
                return bean;
            }
        };
    }
}
