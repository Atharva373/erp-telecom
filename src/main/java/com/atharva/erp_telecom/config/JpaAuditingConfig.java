package com.atharva.erp_telecom.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Fills the @CreatedDate / @LastModifiedDate timestamps. It lives here rather than on the application class so that
 * slice tests such as @WebMvcTest, which start no JPA, can still load the application class.
 */
@Configuration
@EnableJpaAuditing
public class JpaAuditingConfig {
}
