package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

class MlClientTest {
    @Test
    void sendsAllRequiredFieldsAndReturnsCompletePrediction() {
        RestTemplate http = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo("http://ml.test/predict"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Content-Type", MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.equalTo(""))))
                .andExpect(content().json("""
                        {
                          "type":"flood",
                          "people_affected":240,
                          "urgency":3,
                          "hazard_intensity":7.5,
                          "pop_density":5000,
                          "road_blocked":1,
                          "hours_since_start":0.0
                        }
                        """))
                .andRespond(withSuccess("""
                        {"severity":"High","score":6.5,"confidence":0.91,
                         "needs":{"medical_kits":100,"food_kits":200}}
                        """, MediaType.APPLICATION_JSON));

        Map<String, Object> result = new MlClient("http://ml.test", http).predict(features());

        assertTrue(result.containsKey("severity"));
        assertTrue(result.containsKey("score"));
        assertTrue(result.containsKey("confidence"));
        assertTrue(result.containsKey("needs"));
        server.verify();
    }

    @Test
    void rejectsMissingFieldsBeforeSendingRequest() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> new MlClient("http://ml.test", new RestTemplate()).predict(Map.of()));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertTrue(error.getReason().contains("missing required fields"));
    }

    @Test
    void rejectsBooleanRoadFlagBecauseModelRequiresNumericEncoding() {
        Map<String, Object> invalid = features();
        invalid.put("road_blocked", true);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> new MlClient("http://ml.test", new RestTemplate()).predict(invalid));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertTrue(error.getReason().contains("road_blocked must be a number"));
    }

    @Test
    void reportsPythonHttpErrorsSeparatelyFromConnectionFailures() {
        RestTemplate http = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo("http://ml.test/predict"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withBadRequest().body("{\"error\":\"invalid input\"}"));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> new MlClient("http://ml.test", http).predict(features()));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertTrue(error.getReason().contains("ML service returned HTTP 400"));
        assertTrue(error.getReason().contains("invalid input"));
        server.verify();
    }

    private static Map<String, Object> features() {
        Map<String, Object> features = new LinkedHashMap<>();
        features.put("type", "flood");
        features.put("people_affected", 240);
        features.put("urgency", 3);
        features.put("hazard_intensity", 7.5);
        features.put("pop_density", 5000);
        features.put("road_blocked", 1);
        features.put("hours_since_start", 0.0);
        return features;
    }
}
