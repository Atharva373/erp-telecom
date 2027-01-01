package com.atharva.erp_telecom.demo;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Fills an EMPTY database for the one-command demo, and leaves any other database alone. It runs after RoleSeeder,
 * whose roles the users need. The users come last, so whoever can log in finds complete data, and a start that was
 * interrupted can be recognised by the missing users.
 */
@Slf4j
@Component
@Profile("demo")
@Order(2)
@RequiredArgsConstructor
class DemoData implements ApplicationRunner {

    private final JdbcTemplate jdbc;
    private final DemoBase base;
    private final DemoStory story;
    private final DemoUsers users;

    /** The port of the computer, which is not always the one inside the container (PHOTON_PORT). */
    @Value("${photon.demo.port:${server.port}}")
    private String port;

    @Override
    public void run(ApplicationArguments args) {
        if (exists("SELECT EXISTS (SELECT 1 FROM companies) OR EXISTS (SELECT 1 FROM users) "
                + "OR EXISTS (SELECT 1 FROM business_entity)")) {
            if (exists("SELECT EXISTS (SELECT 1 FROM companies WHERE created_by = 'demo') "
                    + "AND NOT EXISTS (SELECT 1 FROM users WHERE user_name = '" + DemoUsers.ADMIN + "')")) {
                throw new IllegalStateException("The first start of the demo was interrupted, so its data is incomplete. "
                        + "Remove it with 'docker compose -f docker-compose.demo.yml down -v' and start again");
            }
            log.info("The database is not empty; the demo data is left as it is");
            return;
        }
        log.info("Empty database: making the demo data");
        base.create();
        story.tell();
        users.create();
        log.info("The demo is ready: http://localhost:{}/swagger-ui.html", port);
    }

    private boolean exists(String sql) {
        return Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class));
    }
}
