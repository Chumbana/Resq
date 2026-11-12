package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

class OpenMeteoServiceTest {
    @Test
    void returnsAttributedCurrentConditionsHourlyAndSevenDayForecast() {
        RestTemplate http = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("forecast_days=7"),
                        org.hamcrest.Matchers.containsString("forecast_hours=24"))))
                .andRespond(withSuccess("""
                        {
                          "timezone":"Asia/Kolkata",
                          "current":{
                            "temperature_2m":29.4,"apparent_temperature":32.1,
                            "relative_humidity_2m":74,"precipitation":0.2,
                            "weather_code":2,"wind_speed_10m":11.5,"wind_direction_10m":180
                          },
                          "daily":{
                            "time":["2026-11-01","2026-11-02","2026-11-03","2026-11-04","2026-11-05","2026-11-06","2026-11-07"],
                            "weather_code":[2,61,3,1,0,2,61],
                            "temperature_2m_max":[31,30,29,30,31,32,28],
                            "temperature_2m_min":[24,24,23,23,24,24,22],
                            "precipitation_probability_max":[10,80,40,20,5,10,90],
                            "precipitation_sum":[0,18,4,0,0,0,55]
                          },
                          "hourly":{
                            "time":["2026-11-01T18:00","2026-11-01T19:00"],
                            "temperature_2m":[29,28],
                            "weather_code":[2,61],
                            "precipitation_probability":[10,70],
                            "precipitation":[0,1.4]
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        Map<String, Object> result = new OpenMeteoService(http).weatherSummary("Chennai", 13.08, 80.27);

        assertEquals("Open-Meteo", result.get("source"));
        assertEquals("https://open-meteo.com/", result.get("source_url"));
        assertEquals(13.08, result.get("latitude"));
        assertEquals(80.27, result.get("longitude"));
        assertEquals("Partly cloudy", result.get("condition"));
        assertEquals(32.1, result.get("feels_like"));
        assertTrue(((String) result.get("fetched_at")).endsWith("Z"));

        List<?> forecast = (List<?>) result.get("forecast");
        assertEquals(7, forecast.size());
        assertEquals(55.0, ((Map<?, ?>) forecast.get(6)).get("precipitation_mm"));

        List<?> hourly = (List<?>) result.get("hourly_forecast");
        assertEquals(2, hourly.size());
        assertEquals("2026-11-01T18:00", ((Map<?, ?>) hourly.get(0)).get("time"));
        assertEquals(70.0, ((Map<?, ?>) hourly.get(1)).get("precipitation_probability"));
        assertFalse(((String) result.get("risk_note")).isBlank());
        server.verify();
    }

    @Test
    void reportsProviderFailureAsBadGatewayInsteadOfReturningSyntheticForecast() {
        RestTemplate http = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("api.open-meteo.com/v1/forecast")))
                .andRespond(withServerError());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> new OpenMeteoService(http).weatherSummary("Chennai", 13.08, 80.27));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertTrue(error.getReason().contains("provider is unavailable"));
        server.verify();
    }

    @Test
    void rejectsInvalidCoordinatesBeforeCallingProvider() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> new OpenMeteoService(new RestTemplate()).weatherSummary("Chennai", 100.0, 80.27));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertTrue(error.getReason().contains("Invalid latitude/longitude"));
    }
}
