package com.resq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Downloads and normalizes GDACS event features into the shared disaster-event table. */
@Service
public class GdacsService {
    private static final Logger log = LoggerFactory.getLogger(GdacsService.class);
    private static final String SEARCH_URL =
            "https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH";
    private static final Map<String, String> EVENT_TYPES = Map.of(
            "EQ", "earthquake",
            "FL", "flood",
            "TC", "cyclone",
            "WF", "wildfire");

    private final ApiClient http;
    private final DisasterEventRepo events;
    private final ObjectMapper json;

    public GdacsService(ApiClient http, DisasterEventRepo events, ObjectMapper json) {
        this.http = http;
        this.events = events;
        this.json = json;
    }

    public int syncRecent() throws Exception {
        String response = http.getJson(SEARCH_URL);
        JsonNode root = json.readTree(response);
        if (!root.path("features").isArray()) {
            throw new IllegalStateException("GDACS returned an unexpected event-list response");
        }

        int saved = 0;
        Set<String> seen = new HashSet<>();
        for (JsonNode feature : root.path("features")) {
            JsonNode properties = feature.path("properties");
            String eventCode = properties.path("eventtype").asText("").toUpperCase(Locale.ROOT);
            String eventType = EVENT_TYPES.get(eventCode);
            if (eventType == null) continue;

            String sourceId = properties.path("eventid").asText("");
            if (sourceId.isBlank()) continue;
            String episodeId = properties.path("episodeid").asText("");
            String externalId = eventCode + ":" + sourceId + ":" + episodeId;
            if (!seen.add(externalId)) continue;

            Double[] coordinates = coordinates(feature.path("geometry"));
            if (coordinates == null) log.debug("GDACS event {} has no usable location", externalId);

            DisasterEvent event = events.findBySourceAndExternalId("GDACS", externalId)
                    .orElseGet(DisasterEvent::new);
            event.source = "GDACS";
            event.externalId = externalId;
            event.category = eventType;
            event.title = firstNonBlank(properties.path("name").asText(null),
                    properties.path("eventname").asText(null), eventType);
            event.description = properties.path("description").asText(null);
            event.affectedArea = firstNonBlank(properties.path("country").asText(null),
                    properties.path("eventname").asText(null));
            event.lat = coordinates == null ? null : coordinates[1];
            event.lon = coordinates == null ? null : coordinates[0];
            event.eventTime = parseInstant(properties.path("fromdate").asText(null));
            event.sourceUpdatedAt = parseInstant(properties.path("datemodified").asText(null));
            event.officialAlertLevel = blankToNull(properties.path("alertlevel").asText(null));
            event.officialAlertScore = properties.path("alertscore").isNumber()
                    ? properties.path("alertscore").asDouble() : null;
            event.impactSummary = blankToNull(properties.path("severitydata").path("severitytext").asText(null));
            event.status = status(properties, event.eventTime);
            event.url = httpsUrl(properties.path("url").path("report").asText(null));
            event.imageUrl = null;
            event.fetchedAt = Instant.now();
            events.save(event);
            saved++;
        }
        return saved;
    }

    private static String status(JsonNode properties, Instant start) {
        JsonNode current = properties.path("iscurrent");
        if (!current.isMissingNode() && !current.isNull()) {
            String value = current.asText();
            if ("true".equalsIgnoreCase(value)) return "open";
            if ("false".equalsIgnoreCase(value)) return "closed";
        }
        Instant end = parseInstant(properties.path("todate").asText(null));
        if (end != null) return end.isBefore(Instant.now()) ? "closed" : "open";
        return start == null ? "unknown" : "open";
    }

    private static Double[] coordinates(JsonNode geometry) {
        JsonNode coordinates = geometry.path("coordinates");
        while (coordinates.isArray() && coordinates.size() > 0 && !coordinates.get(0).isNumber()) {
            coordinates = coordinates.get(0);
        }
        if (!coordinates.isArray() || coordinates.size() < 2
                || !coordinates.get(0).isNumber() || !coordinates.get(1).isNumber()) return null;
        double longitude = coordinates.get(0).asDouble();
        double latitude = coordinates.get(1).asDouble();
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) return null;
        return new Double[] { longitude, latitude };
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException ignoredLocalDateTime) {
                try {
                    return LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC);
                } catch (DateTimeParseException ignoredDate) {
                    return null;
                }
            }
        }
    }

    private static String httpsUrl(String value) {
        return value != null && value.startsWith("https://") ? value : null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return "";
    }
}
