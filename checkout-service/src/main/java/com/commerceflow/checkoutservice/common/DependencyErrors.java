package com.commerceflow.checkoutservice.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns an unreachable or slow data store into a 503 that clients can retry. */
@RestControllerAdvice
class DependencyErrors {

	private static final Logger log = LoggerFactory.getLogger(DependencyErrors.class);

	@ExceptionHandler({ RedisConnectionFailureException.class, QueryTimeoutException.class })
	ProblemDetail unavailable(Exception ex) {
		log.warn("Dependency unavailable: {}", ex.getMessage());
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"Temporarily unavailable, please try again");
	}

}
