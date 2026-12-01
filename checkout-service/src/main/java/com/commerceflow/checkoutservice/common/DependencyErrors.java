package com.commerceflow.checkoutservice.common;

import java.sql.SQLException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns an unreachable or slow data store into a 503 that clients can retry. */
@RestControllerAdvice
class DependencyErrors {

	private static final Logger log = LoggerFactory.getLogger(DependencyErrors.class);

	@ExceptionHandler({ DataAccessResourceFailureException.class, CannotCreateTransactionException.class,
			QueryTimeoutException.class })
	ProblemDetail unavailable(Exception ex) {
		log.warn("Dependency unavailable: {}", ex.getMessage());
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"Temporarily unavailable, please try again");
	}

	/** A connection cut in the middle of a query arrives as a generic error with a telling SQL state. */
	@ExceptionHandler
	ProblemDetail other(DataAccessException ex) {
		if (NestedExceptionUtils.getMostSpecificCause(ex) instanceof SQLException sql && sql.getSQLState() != null
				&& (sql.getSQLState().startsWith("08") || sql.getSQLState().startsWith("57P"))) {
			return unavailable(ex);
		}
		throw ex;
	}

}
