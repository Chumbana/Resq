
package com.resq;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Talks to the Python AI service (ml-service/server.py) over HTTP. */
@Component
public class MlClient {
    private static final Logger log = LoggerFactory.getLogger(MlClient.class);
    private final RestTemplate http;
    private final String base;

    @Autowired
    public MlClient(@Value("${resq.ml.url}") String base) {
        this(base, createHttpClient());
    }

    MlClient(String base, RestTemplate http) {
        this.base = base;
        this.http = http;
    }

    private static RestTemplate createHttpClient() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(3000);
        f.setReadTimeout(120000);
        return new RestTemplate(f);
    }

    public Map<String, Object> ping() {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> r = http.getForObject(base + "/health", Map.class);
            return r != null ? r : Map.of("status", "unknown");
        } catch (RestClientException e) {
            return Map.of("status", "unavailable", "detail", "Start ml-service on port 5000");
        }
    }

    /** Sends incident features, gets back {severity, score, confidence, needs{...}}. */
    public Map<String, Object> predict(Map<String, Object> features) {
        validatePredictionFeatures(features);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
HttpEntity<String> entity = new HttpEntity<>(Dto.json(features), headers);        try {
            log.info("Sending validated incident features to ML service: keys={}, values={}",
                    features.keySet(), features);
                ResponseEntity<Map<String, Object>> response = http.exchange(
                    base + "/predict", HttpMethod.POST, entity,
                    new ParameterizedTypeReference<Map<String, Object>>() {});
            Map<String, Object> result = response.getBody();
            if (result == null || !result.keySet().containsAll(List.of("severity", "score", "confidence", "needs")))
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "ML service returned an incomplete prediction; expected severity, score, confidence, and needs.");
            return result;

        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "ML service returned HTTP " + e.getStatusCode()
                            + ": " + e.getResponseBodyAsString(),
                    e
            );

        } catch (RestClientException e) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Cannot connect to ML service at " + base
                            + ". Check that ml-service is running and the URL is correct.",
                    e
            );
        }
    }

    private static void validatePredictionFeatures(Map<String, Object> features) {
        List<String> required = List.of("type", "people_affected", "urgency", "hazard_intensity",
                "pop_density", "road_blocked", "hours_since_start");
        if (features == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid incident prediction data: prediction features are missing.");
        }
        List<String> missing = required.stream().filter(key -> !features.containsKey(key)).toList();
        if (!missing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid incident prediction data: missing required fields " + missing);
        }
        Object type = features.get("type");
        if (!(type instanceof String value) || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Invalid incident prediction data: type must be a non-empty string.");
        }
        validateNumber(features, "people_affected", 1, 5000);
        validateNumber(features, "urgency", 1, 3);
        validateNumber(features, "hazard_intensity", 0, 10);
        validateNumber(features, "pop_density", 50, 20000);
        validateNumber(features, "road_blocked", 0, 1);
        validateNumber(features, "hours_since_start", 0, 72);
        Object blocked = features.get("road_blocked");
        if (blocked instanceof Number number && number.doubleValue() != Math.rint(number.doubleValue())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid incident prediction data: road_blocked must be 0 or 1.");
        }
    }

    private static void validateNumber(Map<String, Object> features, String field, double min, double max) {
        Object value = features.get(field);
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() < min || number.doubleValue() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid incident prediction data: " + field + " must be a number between " + min + " and " + max + ".");
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> allocate(Map<String, Object> payload) {
        try {
            return http.postForObject(base + "/allocate", payload, Map.class);
        } catch (RestClientException e) {
            return Map.of("fallback", true);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> simulate(Map<String, Object> payload) {
        try {
            return http.postForObject(base + "/simulate", payload, Map.class);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Simulation service unavailable");
        }
    }

    public void retrain() {
        try {
            http.postForObject(base + "/retrain", Map.of(), Map.class);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI service is not running.");
        }
    }

    public Map<String, Object> severityExplanation(Map<String, Object> features, Map<String, Object> aiResult) {
        Map<String, Object> body = new LinkedHashMap<>(features);
        body.put("severity", aiResult.get("severity"));
        body.put("score", aiResult.get("score"));
        body.put("confidence", aiResult.get("confidence"));
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> r = http.postForObject(base + "/explain-severity", body, Map.class);
            return r != null ? r : Map.of();
        } catch (RestClientException e) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("factors", java.util.List.of(
                    Map.of("name", "AI model output", "contribution", aiResult.get("severity")),
                    Map.of("name", "confidence", "contribution", aiResult.get("confidence"))));
            fallback.put("data_completeness", "partial");
            fallback.put("note", "Detailed explanation unavailable — ML service offline.");
            return fallback;
        }
    }
}
