package com.resq;

import java.net.URI;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class ApiClient {
    private final RestClient rc;

    public ApiClient() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(8000);
        f.setReadTimeout(60000);
        this.rc = RestClient.builder().requestFactory(f).build();
    }

    public String get(String url, Map<String, String> headers) {
        try {
            return rc.get()
                    .uri(URI.create(url))
                    .headers(h -> headers.forEach(h::set))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "External API failed: " + e.getMessage()
            );
        }
    }

    public String getJson(String url) {
        return get(url, Map.of("Accept", "application/json"));
    }

    public String get(String url) {
        return get(url, Map.of());
    }
}