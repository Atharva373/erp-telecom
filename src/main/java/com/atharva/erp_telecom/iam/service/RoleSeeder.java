package com.atharva.erp_telecom.iam.service;

import com.atharva.erp_telecom.iam.persistence.entity.Role;
import com.atharva.erp_telecom.iam.persistence.repository.RoleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/*
    Makes sure the roles the code depends on exist in every database, including a brand-new one.
    UserAuthService gives every new user ROLE_USER and fails with "Role not found" if the row is
    missing; the controllers check hasRole('ADMIN') and, for sales work, hasRole('AGENT') and, for
    payments, hasRole('FINANCE'); hasRole('AUDITOR') only reads the financial reports. Before this, the rows only existed if someone
    had inserted them by hand, so a fresh Postgres container broke registration.
    Idempotent: only inserts a role that is not there yet, so it is safe on every startup.
*/
@Component
@Order(1)
public class RoleSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RoleSeeder.class);

    static final List<String> REQUIRED_ROLES = List.of(UserAuthService.DEFAULT_ROLE, "ROLE_ADMIN", "ROLE_AGENT",
            "ROLE_FINANCE", "ROLE_AUDITOR");

    private final RoleRepository roleRepository;

    public RoleSeeder(RoleRepository roleRepository) {
        this.roleRepository = roleRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (String roleName : REQUIRED_ROLES) {
            if (roleRepository.findByRoleName(roleName).isEmpty()) {
                roleRepository.save(new Role(roleName));
                log.info("Seeded missing role {}", roleName);
            }
        }
    }
}
