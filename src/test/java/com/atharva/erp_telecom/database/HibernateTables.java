package com.atharva.erp_telecom.database;

import com.atharva.erp_telecom.ErpTelecomApplication;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateProperties;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateSettings;
import org.springframework.boot.autoconfigure.orm.jpa.JpaProperties;
import org.springframework.boot.orm.jpa.EntityManagerFactoryBuilder;
import org.springframework.boot.test.context.TestComponent;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;

/** Lets Hibernate make the tables that the entities ask for. */
@TestComponent
@RequiredArgsConstructor
class HibernateTables {

    private final EntityManagerFactoryBuilder builder;
    private final JpaProperties jpa;
    private final HibernateProperties hibernate;

    void createIn(DataSource database) {
        Map<String, Object> settings = new HashMap<>(
                hibernate.determineHibernateProperties(jpa.getProperties(), new HibernateSettings()));
        settings.put("hibernate.hbm2ddl.auto", "update");
        var factory = builder.dataSource(database)
                .packages(ErpTelecomApplication.class)
                .persistenceUnit("expected")
                .properties(settings)
                .build();
        factory.afterPropertiesSet();
        factory.destroy();
    }
}
