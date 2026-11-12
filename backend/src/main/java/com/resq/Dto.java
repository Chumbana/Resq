package com.resq;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Turns database objects into the JSON the frontend expects. */
@Component
public class Dto {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final IncidentRepo incidents;
    private final UserRepo users;

    public Dto(IncidentRepo incidents, UserRepo users) {
        this.incidents = incidents;
        this.users = users;
    }

    public static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static Map<String, Integer> parse(String text) {
        try {
            return MAPPER.readValue(text == null || text.isBlank() ? "{}" : text, new TypeReference<Map<String, Integer>>() {});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String title(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public Map<String, Object> user(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.id);
        m.put("name", u.name);
        m.put("email", u.email);
        m.put("role", u.role);
        m.put("org_name", u.orgName);
        m.put("phone", u.phone);
        m.put("lat", u.lat);
        m.put("lon", u.lon);
        m.put("location_name", u.locationName);
        return m;
    }

    public Map<String, Object> incident(Incident i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", i.id);
        m.put("type", i.type);
        m.put("area", i.area);
        m.put("title", title(i.type) + " – " + i.area);
        m.put("description", i.description);
        m.put("lat", i.lat);
        m.put("lon", i.lon);
        m.put("location_name", i.locationName);
        m.put("people_affected", i.peopleAffected);
        m.put("urgency", i.urgency);
        m.put("road_blocked", i.roadBlocked);
        m.put("severity", i.severity);
        m.put("severity_score", i.severityScore);
        m.put("confidence", i.confidence);
        m.put("needs", parse(i.needsJson));
        m.put("status", i.status);
        m.put("verification_status", i.verificationStatus);
        m.put("incident_group_id", i.incidentGroupId);
        m.put("image_path", i.imagePath);
        m.put("source", i.source);
        m.put("duplicate_hints", parseList(i.duplicateHintsJson));
        m.put("severity_explanation", parseObject(i.severityExplanationJson));
        m.put("created_at", i.createdAt.toString());
        return m;
    }

    private static List<?> parseList(String text) {
        try {
            return MAPPER.readValue(text == null || text.isBlank() ? "[]" : text, List.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    public static Object parseObject(String text) {
        try {
            return MAPPER.readValue(text == null || text.isBlank() ? "{}" : text, Object.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObjectMap(String text) {
        try {
            return MAPPER.readValue(text == null || text.isBlank() ? "{}" : text, Map.class);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    public Map<String, Object> task(Task t) {
        Incident inc = incidents.findById(t.incidentId).orElseThrow();
        User ngo = users.findById(t.ngoId).orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.id);
        m.put("status", t.status);
        m.put("plan", parse(t.planJson));
        m.put("distance_km", t.distanceKm);
        m.put("eta_hours", t.etaHours);
        m.put("ngo", ngo.orgName != null ? ngo.orgName : ngo.name);
        m.put("ngo_lat", ngo.lat);
        m.put("ngo_lon", ngo.lon);
        m.put("ngo_location_name", ngo.locationName);
        m.put("incident", incident(inc));
        m.put("explanation", parseObject(t.explanationJson));
        m.put("created_at", t.createdAt.toString());
        return m;
    }
}
