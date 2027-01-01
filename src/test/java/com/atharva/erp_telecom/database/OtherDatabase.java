package com.atharva.erp_telecom.database;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.sql.DataSource;

/** One more empty database on the server of a test. */
final class OtherDatabase {

    private OtherDatabase() {
    }

    static DataSource create(PostgreSQLContainer<?> server, String name) {
        new JdbcTemplate(at(server, server.getDatabaseName())).execute("CREATE DATABASE " + name);
        return at(server, name);
    }

    private static DataSource at(PostgreSQLContainer<?> server, String name) {
        String url = "jdbc:postgresql://" + server.getHost() + ":" + server.getFirstMappedPort() + "/" + name;
        return new DriverManagerDataSource(url, server.getUsername(), server.getPassword());
    }
}
