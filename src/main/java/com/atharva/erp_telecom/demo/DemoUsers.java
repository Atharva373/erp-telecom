package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.iam.persistence.entity.User;
import com.atharva.erp_telecom.iam.service.UserAuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** One user per role, all with the password from the README. */
@Component
@Profile("demo")
class DemoUsers {

    static final String ADMIN = "admin";
    static final String AGENT = "agent";
    static final String FINANCE = "finance";
    static final String AUDITOR = "auditor";

    private static final Map<String, String> ROLES = new LinkedHashMap<>();

    static {
        ROLES.put(ADMIN, "ROLE_ADMIN");
        ROLES.put(AGENT, "ROLE_AGENT");
        ROLES.put(FINANCE, "ROLE_FINANCE");
        ROLES.put(AUDITOR, "ROLE_AUDITOR");
    }

    private final UserAuthService users;
    private final String password;

    DemoUsers(UserAuthService users, @Value("${photon.demo.password}") String password) {
        this.users = users;
        this.password = password;
    }

    @Transactional
    public void create() {
        ROLES.forEach((name, role) -> {
            User user = new User();
            user.setUserName(name);
            user.setPassword(password);
            user.setUserFirstName("Demo");
            user.setUserLastName(name);
            users.registerNewUser(user);
            users.assignRoles(name, Set.of(role));
        });
    }
}
