package com.atharva.erp_telecom;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

// Starts the whole app against the compose PostgreSQL; the Kafka listener is not needed here.
@SpringBootTest(properties = {
		"photon.usage.listener.auto-startup=false",
		"spring.kafka.admin.auto-create=false"
})
class ErpTelecomApplicationTests {

	@Test
	void contextLoads() {
	}

}
