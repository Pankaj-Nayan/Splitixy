package com.splitixy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "splitixy.recurring.enabled=false")
class SplitixyWebApplicationTests {

	@Test
	void contextLoads() {
	}

}
