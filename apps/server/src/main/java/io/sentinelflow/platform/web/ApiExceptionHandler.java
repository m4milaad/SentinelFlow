package io.sentinelflow.platform.web;

import io.sentinelflow.security.ApiKeyController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Sanitizes uncaught API exceptions so clients do not receive internal details. Not for the admin login and the block
 * list: there Spring Security answers, with 401 for a missing login. A new feature package belongs in this list.
 */
@RestControllerAdvice(basePackages = {
    "io.sentinelflow.adaptive", "io.sentinelflow.alerts", "io.sentinelflow.geo", "io.sentinelflow.history",
    "io.sentinelflow.loadtest", "io.sentinelflow.monitoring", "io.sentinelflow.ratelimit", "io.sentinelflow.schedule"
}, assignableTypes = ApiKeyController.class)
public class ApiExceptionHandler {
    private static final Logger logger = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler({
        IllegalArgumentException.class,
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class,
        BindException.class,
        TypeMismatchException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequest(Exception exception) {
        logger.warn("Rejected API request", exception);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("Invalid request"));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiErrorResponse> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.getStatus()).body(new ApiErrorResponse(exception.getMessage()));
    }

    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    public ResponseEntity<ApiErrorResponse> handleRedisFailure(org.springframework.dao.DataAccessException exception) {
        logger.warn("Redis failed during an API request: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiErrorResponse("Redis cannot be reached. Try again once it is back"));
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(org.springframework.security.access.AccessDeniedException exception) {
        logger.warn("Access denied", exception);
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ApiErrorResponse("Access denied"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpectedException(Exception exception) {
        if (exception instanceof ErrorResponse error) {
            // Spring already knows the right client error (405, 413, 415, missing parameter, ...)
            logger.warn("Rejected API request", exception);
            return ResponseEntity.status(error.getStatusCode())
                    .body(new ApiErrorResponse(HttpStatus.valueOf(error.getStatusCode().value()).getReasonPhrase()));
        }
        logger.error("Unhandled API exception", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("Internal server error"));
    }
}
