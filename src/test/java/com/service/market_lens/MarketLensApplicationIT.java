package com.service.market_lens;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Import(TestDatabase.class)
@Testcontainers(disabledWithoutDocker = true)
class MarketLensApplicationIT {

	@Test
	void contextLoads() {
	}

}
