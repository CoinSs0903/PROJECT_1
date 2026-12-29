package com.auction;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "app.time-compensation.enabled=false")
class AuctionApplicationTests {

	@Test
	void contextLoads() {
	}

}
