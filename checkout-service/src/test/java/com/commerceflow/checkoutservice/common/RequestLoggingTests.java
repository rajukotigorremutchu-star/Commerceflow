package com.commerceflow.checkoutservice.common;

import com.commerceflow.checkoutservice.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingTests {

	@Autowired
	MockMvc mvc;

	@Test
	void keepsASafeRequestIdAndLogsIt(CapturedOutput output) throws Exception {
		mvc.perform(get("/api/products").header("X-Request-Id", "trace-123"))
			.andExpect(header().string("X-Request-Id", "trace-123"));
		assertThat(output.getAll().lines())
			.anyMatch((l) -> l.contains("trace-123") && l.contains("GET /api/products status=200 durationMs="));
	}

	@Test
	void replacesAnUnsafeRequestId(CapturedOutput output) throws Exception {
		mvc.perform(get("/api/products").header("X-Request-Id", "bad\nFAKE LOG LINE"))
			.andExpect(header().string("X-Request-Id", matchesPattern("[0-9a-f-]{36}")));
		assertThat(output.getAll()).doesNotContain("FAKE LOG LINE");
	}

	@Test
	void exposesLivenessAndReadiness() throws Exception {
		mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
		mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
	}

}
