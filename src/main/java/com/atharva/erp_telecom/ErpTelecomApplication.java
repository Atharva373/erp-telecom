package com.atharva.erp_telecom;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.TimeZone;

@SpringBootApplication
@EnableJpaAuditing // Added this annotation for enabling the created and updated timestamps.
public class ErpTelecomApplication {

	static {
		// Must run before the first database connection: Postgres rejects the legacy name "Asia/Calcutta".
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
	}
	public static void main(String[] args) {
		SpringApplication.run(ErpTelecomApplication.class, args);
	}

}
