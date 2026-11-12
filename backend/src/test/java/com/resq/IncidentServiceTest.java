package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class IncidentServiceTest {
    @Test
    void buildsAllPythonPredictionFieldsFromIncidentData() {
        Incident incident = new Incident();
        incident.type = "flood";
        incident.peopleAffected = 240;
        incident.urgency = "High";
        incident.hazardIntensity = 7.5;
        incident.roadBlocked = true;

        Map<String, Object> features = IncidentService.buildPredictionFeatures(incident, 3);

        assertEquals(List.of("type", "people_affected", "urgency", "hazard_intensity",
                        "pop_density", "road_blocked", "hours_since_start"),
                List.copyOf(features.keySet()));
        assertEquals("flood", features.get("type"));
        assertEquals(240, features.get("people_affected"));
        assertEquals(3, features.get("urgency"));
        assertEquals(7.5, features.get("hazard_intensity"));
        assertEquals(Incident.DEFAULT_POPULATION_DENSITY, features.get("pop_density"));
        assertEquals(1, features.get("road_blocked"));
        assertEquals(0.0, features.get("hours_since_start"));
        assertInstanceOf(Number.class, features.get("people_affected"));
        assertInstanceOf(Number.class, features.get("hazard_intensity"));
        assertInstanceOf(Number.class, features.get("road_blocked"));
    }

    @Test
    void rejectsUnsupportedIncidentTypesBeforeCallingMl() {
        Incident incident = new Incident();
        incident.type = "storm";
        incident.peopleAffected = 1;
        incident.hazardIntensity = 5;

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> IncidentService.buildPredictionFeatures(incident, 2));

        assertEquals(400, error.getStatusCode().value());
        org.junit.jupiter.api.Assertions.assertTrue(error.getReason().contains("type must be one of"));
    }
}
