package io.sentinelflow.client;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

public class RateLimitExceededException extends ErrorResponseException {

    private static final long serialVersionUID = 1L;

    private final transient RateLimitResult result;

    public RateLimitExceededException(RateLimitResult result) {
        super(HttpStatus.TOO_MANY_REQUESTS);
        this.result = result;
        setDetail("Too many requests");
        if (result.retryAfter() != null) {
            getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(result.retryAfter().toSeconds()));
        }
    }

    public RateLimitResult getResult() {
        return result;
    }
}
