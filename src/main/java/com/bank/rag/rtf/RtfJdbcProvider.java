package com.bank.rag.rtf;

import javax.sql.DataSource;

import com.bank.rag.config.AppProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * RTF 源库连接池。
 *
 * 注意：不要把它暴露成 DataSource Bean，否则 Spring Boot 的 DataSourceAutoConfiguration
 * 会退让，JPA 会误用 RTF 源库。这里只暴露 JdbcTemplate，让主库仍然由 spring.datasource 管理。
 */
@Component
@ConditionalOnProperty(prefix = "app.rtf", name = "enabled", havingValue = "true")
public class RtfJdbcProvider {

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;

    public RtfJdbcProvider(AppProperties props) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(props.getRtf().getUrl());
        config.setUsername(props.getRtf().getUsername());
        config.setPassword(props.getRtf().getPassword());
        config.setMaximumPoolSize(3);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(5000);
        config.setPoolName("rtf-pool");
        this.dataSource = new HikariDataSource(config);
        this.jdbc = new JdbcTemplate(dataSource);
    }

    public JdbcTemplate jdbc() {
        return jdbc;
    }

    public DataSource dataSource() {
        return dataSource;
    }

    @PreDestroy
    public void close() {
        dataSource.close();
    }
}
