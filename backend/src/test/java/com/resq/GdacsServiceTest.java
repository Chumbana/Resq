package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GdacsServiceTest {
    @Test
    void normalizesSupportedEventsAndSkipsUnsupportedTypes() throws Exception {
        ApiClient http = mock(ApiClient.class);
        DisasterEventRepo events = mock(DisasterEventRepo.class);
        when(http.getJson("https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH"))
                .thenReturn("""
                        {"features":[
                          {"type":"Feature","geometry":{"type":"Point","coordinates":[77.2,28.6]},
                           "properties":{"eventtype":"EQ","eventid":42,"episodeid":3,"name":"Earthquake near Delhi",
                           "description":"A source description","country":"India","fromdate":"2026-11-08T10:00:00",
                           "datemodified":"2026-11-08T10:30:00","alertlevel":"Orange","alertscore":2,
                           "iscurrent":"true","url":{"report":"https://www.gdacs.org/report.aspx?id=42"},
                           "severitydata":{"severitytext":"Moderate impact"}}},
                          {"type":"Feature","geometry":{"type":"Point","coordinates":[0,0]},
                           "properties":{"eventtype":"DR","eventid":43,"episodeid":1,"name":"Drought"}}
                        ]}
                        """);
        when(events.findBySourceAndExternalId("GDACS", "EQ:42:3")).thenReturn(Optional.empty());
        when(events.save(any(DisasterEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));

        int saved = new GdacsService(http, events, new ObjectMapper()).syncRecent();

        assertEquals(1, saved);
        var savedRecord = org.mockito.ArgumentCaptor.forClass(DisasterEvent.class);
        org.mockito.Mockito.verify(events).save(savedRecord.capture());
        DisasterEvent event = savedRecord.getValue();
        assertEquals("GDACS", event.source);
        assertEquals("EQ:42:3", event.externalId);
        assertEquals("earthquake", event.category);
        assertEquals(28.6, event.lat);
        assertEquals(77.2, event.lon);
        assertEquals("Orange", event.officialAlertLevel);
        assertEquals("open", event.status);
        assertEquals("https://www.gdacs.org/report.aspx?id=42", event.url);
        assertNull(event.imageUrl);
    }

    @Test
    void storesEventsWithoutInventingMissingCoordinatesOrDates() throws Exception {
        ApiClient http = mock(ApiClient.class);
        DisasterEventRepo events = mock(DisasterEventRepo.class);
        when(http.getJson(any())).thenReturn("""
                {"features":[{"type":"Feature","geometry":{},
                "properties":{"eventtype":"FL","eventid":51,"episodeid":1,"name":"Flood warning",
                "iscurrent":"true","url":{}}}]}
                """);
        when(events.findBySourceAndExternalId("GDACS", "FL:51:1")).thenReturn(Optional.empty());
        when(events.save(any(DisasterEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals(1, new GdacsService(http, events, new ObjectMapper()).syncRecent());
        var savedRecord = org.mockito.ArgumentCaptor.forClass(DisasterEvent.class);
        org.mockito.Mockito.verify(events).save(savedRecord.capture());
        assertNull(savedRecord.getValue().lat);
        assertNull(savedRecord.getValue().lon);
        assertNull(savedRecord.getValue().eventTime);
    }
}
