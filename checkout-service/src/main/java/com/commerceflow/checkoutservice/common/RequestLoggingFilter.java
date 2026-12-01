package com.commerceflow.checkoutservice.common;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Gives every API request an id that appears on each of its log lines and in the response. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLoggingFilter extends OncePerRequestFilter {

	static final String HEADER = "X-Request-Id";

	private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

	/** Anything else is replaced, so a caller cannot inject fake log lines. */
	private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !request.getRequestURI().startsWith("/api/");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String given = request.getHeader(HEADER);
		String id = given != null && SAFE_ID.matcher(given).matches() ? given : UUID.randomUUID().toString();
		response.setHeader(HEADER, id);
		long start = System.nanoTime();
		try (MDC.MDCCloseable ignored = MDC.putCloseable("requestId", id)) {
			try {
				chain.doFilter(request, response);
			}
			finally {
				log.info("{} {} status={} durationMs={}", request.getMethod(), request.getRequestURI(),
						response.getStatus(), (System.nanoTime() - start) / 1_000_000);
			}
		}
	}

}
