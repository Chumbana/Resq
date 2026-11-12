package com.resq;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.Duration;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;

/** Current conditions and short-range rainfall outlook from Open-Meteo. */
@Service
public class OpenMeteoService {
    private final RestTemplate http;

    @Autowired
    public OpenMeteoService(RestTemplateBuilder builder) {
        this(builder.connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(10))
                .build());
    }

    OpenMeteoService(RestTemplate http) {
        this.http = http;
    }

    public Map<String, Object> weatherSummary(String city, Double lat, Double lon) {
        Forecast response = forecast(city, lat, lon);
        JsonNode current = response.data.path("current");
        JsonNode daily = response.data.path("daily");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("city", response.location);
        result.put("source", "Open-Meteo");
        result.put("source_url", "https://open-meteo.com/");
        result.put("fetched_at", Instant.now().toString());
        result.put("latitude", response.latitude);
        result.put("longitude", response.longitude);
        result.put("timezone", response.data.path("timezone").asText(""));
        result.put("temp", number(current, "temperature_2m"));
        result.put("feels_like", number(current, "apparent_temperature"));
        result.put("condition", condition(current.path("weather_code").asInt(-1)));
        result.put("humidity", number(current, "relative_humidity_2m"));
        result.put("wind", number(current, "wind_speed_10m"));
        result.put("wind_direction", number(current, "wind_direction_10m"));
        result.put("precipitation_mm", number(current, "precipitation"));
        result.put("flood_chance", rainfallRisk(daily, 0).label);
        result.put("forecast", dailyForecast(daily));
        result.put("hourly_forecast", hourlyForecast(response.data.path("hourly")));
        result.put("risk_note", "Rainfall-based outlook only; not an official flood warning.");
        return result;
    }

    public List<Map<String, Object>> rainfallOutlook(String city, Double lat, Double lon) {
        Forecast response = forecast(city, lat, lon);
        JsonNode daily = response.data.path("daily");
        String area = response.location;
        List<Map<String, Object>> outlook = new ArrayList<>();
        JsonNode dates = daily.path("time");
        for (int i = 0; i < dates.size(); i++) {
            RainRisk risk = rainfallRisk(daily, i);
            double rain = valueAt(daily.path("precipitation_sum"), i);
            double probability = valueAt(daily.path("precipitation_probability_max"), i);
            String description = condition(valueAt(daily.path("weather_code"), i).intValue());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("area", area);
            row.put("level", risk.level);
            row.put("level_name", risk.label);
            row.put("days", List.of(Map.of("day", i + 1, "date", dates.get(i).asText(), "warning", String.format(
                    "%s: %s; %.0f%% precipitation probability, %.1f mm forecast.",
                    dates.get(i).asText(), description, probability, rain))));
            row.put("official_warning", false);
            outlook.add(row);
        }
        return outlook;
    }

    private Forecast forecast(String city, Double lat, Double lon) {
        if ((lat == null) != (lon == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Latitude and longitude must be provided together");
        if (lat != null && (!Double.isFinite(lat) || lat < -90 || lat > 90
                || !Double.isFinite(lon) || lon < -180 || lon > 180))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid latitude/longitude");

        double latitude;
        double longitude;
        String location = city == null || city.isBlank() ? "Kolkata" : city.trim();
        if (lat != null) {
            latitude = lat;
            longitude = lon;
        } else {
            JsonNode results = geocode(location);
            if (!results.path("results").isArray() || results.path("results").isEmpty())
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Open-Meteo could not find the requested location");
            JsonNode result = results.path("results").get(0);
            latitude = result.path("latitude").asDouble();
            longitude = result.path("longitude").asDouble();
            location = result.path("name").asText(location);
            if (result.hasNonNull("admin1")) location += ", " + result.path("admin1").asText();
        }

        String url = UriComponentsBuilder.fromUriString("https://api.open-meteo.com/v1/forecast")
                .queryParam("latitude", latitude).queryParam("longitude", longitude)
                .queryParam("current", "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,wind_direction_10m")
                .queryParam("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum")
                .queryParam("hourly", "temperature_2m,precipitation_probability,precipitation,weather_code")
                .queryParam("forecast_days", 7).queryParam("forecast_hours", 24).queryParam("timezone", "auto")
                .build().encode().toUriString();
        JsonNode response;
        try {
            response = http.getForObject(url, JsonNode.class);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Open-Meteo forecast provider is unavailable");
        }
        if (response == null || !response.path("current").isObject()
                || !response.path("daily").path("time").isArray()
                || response.path("daily").path("time").isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Open-Meteo returned an incomplete forecast");
        return new Forecast(response, location, latitude, longitude);
    }

    private JsonNode geocode(String city) {
        if (city.length() > 120)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location must be 120 characters or fewer");
        String url = UriComponentsBuilder.fromUriString("https://geocoding-api.open-meteo.com/v1/search")
                .queryParam("name", city).queryParam("count", 1).queryParam("language", "en")
                .queryParam("format", "json").queryParam("countryCode", "IN").build().encode().toUriString();
        JsonNode result;
        try {
            result = http.getForObject(url, JsonNode.class);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Open-Meteo geocoding provider is unavailable");
        }
        if (result == null)
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Open-Meteo geocoding returned no response");
        return result;
    }

    private List<Map<String, Object>> dailyForecast(JsonNode daily) {
        List<Map<String, Object>> result = new ArrayList<>();
        JsonNode dates = daily.path("time");
        for (int i = 0; i < dates.size(); i++) {
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("day", i + 1);
            day.put("date", dates.get(i).asText());
            day.put("max", valueAt(daily.path("temperature_2m_max"), i));
            day.put("min", valueAt(daily.path("temperature_2m_min"), i));
            day.put("condition", condition(valueAt(daily.path("weather_code"), i).intValue()));
            day.put("precipitation_probability", valueAt(daily.path("precipitation_probability_max"), i));
            day.put("precipitation_mm", valueAt(daily.path("precipitation_sum"), i));
            result.add(day);
        }
        return result;
    }

    private List<Map<String, Object>> hourlyForecast(JsonNode hourly) {
        List<Map<String, Object>> result = new ArrayList<>();
        JsonNode times = hourly.path("time");
        for (int i = 0; i < times.size(); i++) {
            Map<String, Object> hour = new LinkedHashMap<>();
            hour.put("time", times.get(i).asText());
            hour.put("temperature", valueAt(hourly.path("temperature_2m"), i));
            hour.put("condition", condition(valueAt(hourly.path("weather_code"), i).intValue()));
            hour.put("precipitation_probability", valueAt(hourly.path("precipitation_probability"), i));
            hour.put("precipitation_mm", valueAt(hourly.path("precipitation"), i));
            result.add(hour);
        }
        return result;
    }

    private RainRisk rainfallRisk(JsonNode daily, int index) {
        double rain = valueAt(daily.path("precipitation_sum"), index);
        double probability = valueAt(daily.path("precipitation_probability_max"), index);
        if (rain >= 50 || (rain >= 30 && probability >= 60)) return RainRisk.HIGH;
        if (rain >= 20 && probability >= 50) return RainRisk.MODERATE;
        return RainRisk.LOW;
    }

    private Double number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.asDouble() : null;
    }

    private Double valueAt(JsonNode values, int index) {
        return index < values.size() && values.get(index).isNumber() ? values.get(index).asDouble() : 0;
    }

    private String condition(int code) {
        return switch (code) {
            case 0 -> "Clear";
            case 1 -> "Mainly clear";
            case 2 -> "Partly cloudy";
            case 3 -> "Overcast";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 56, 57 -> "Freezing drizzle";
            case 61, 63, 65 -> "Rain";
            case 66, 67 -> "Freezing rain";
            case 71, 73, 75, 77 -> "Snow";
            case 80, 81, 82 -> "Rain showers";
            case 85, 86 -> "Snow showers";
            case 95 -> "Thunderstorm";
            case 96, 99 -> "Thunderstorm with hail";
            default -> "Conditions unavailable";
        };
    }

    private enum RainRisk {
        LOW(1, "Low rain risk"),
        MODERATE(2, "Moderate rain risk"),
        HIGH(3, "High rain risk");

        private final int level;
        private final String label;

        RainRisk(int level, String label) {
            this.level = level;
            this.label = label;
        }
    }

    private record Forecast(JsonNode data, String location, double latitude, double longitude) {}
}
