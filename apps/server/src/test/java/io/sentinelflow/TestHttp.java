package io.sentinelflow;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Real HTTP calls in tests. Error answers are returned, not thrown. */
public class TestHttp {

    private final RestClient client = RestClient.builder()
        .defaultStatusHandler(status -> true, (request, response) -> { })
        .build();

    public <T> ResponseEntity<T> getForEntity(String url, Class<T> type) {
        return client.get().uri(url).retrieve().toEntity(type);
    }

    public <T> ResponseEntity<T> postForEntity(String url, HttpEntity<?> entity, Class<T> type) {
        return request(url, HttpMethod.POST, entity).toEntity(type);
    }

    public <T> ResponseEntity<T> exchange(String url, HttpMethod method, HttpEntity<?> entity,
                                          ParameterizedTypeReference<T> type) {
        return request(url, method, entity).toEntity(type);
    }

    public <T> ResponseEntity<T> exchange(String url, HttpMethod method, HttpEntity<?> entity, Class<T> type) {
        return request(url, method, entity).toEntity(type);
    }

    private RestClient.ResponseSpec request(String url, HttpMethod method, HttpEntity<?> entity) {
        RestClient.RequestBodySpec request = client.method(method).uri(url);
        if (entity != null) {
            request.headers(headers -> headers.addAll(entity.getHeaders()));
            if (entity.getBody() != null) {
                request.body(entity.getBody());
            }
        }
        return request.retrieve();
    }
}
