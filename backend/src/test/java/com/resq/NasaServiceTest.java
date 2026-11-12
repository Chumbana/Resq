package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class NasaServiceTest {
    @Test
    void normalizesEonetPointAndPolygonEventsAndSkipsInvalidCoordinates() throws Exception {
        ApiClient http = mock(ApiClient.class);
        DisasterEventRepo events = mock(DisasterEventRepo.class);
        when(http.getJson("https://eonet.gsfc.nasa.gov/api/v3/events?status=open&days=30&bbox=-180,-90,180,90"))
                .thenReturn("""
                        {"events":[
                          {"id":"EONET_1","title":"Flood near Kolkata","categories":[{"id":"floods"}],
                           "geometry":[{"type":"Point","coordinates":[88.36,22.57],
                           "date":"2026-11-08T10:00:00Z","magnitudeValue":3.5}],
                           "link":"https://eonet.gsfc.nasa.gov/api/v3/events/EONET_1",
                           "description":"Observed flooding","image":"https://example.test/flood.jpg"},
                          {"id":"EONET_2","title":"Storm area","categories":[{"id":"severeStorms"}],
                           "geometry":[{"type":"Polygon","coordinates":[[[10,20],[14,20],[14,24],[10,24],[10,20]]],
                           "date":"2026-11-07T10:00:00Z"}],"closed":"2026-11-08T10:00:00Z"},
                          {"id":"EONET_3","title":"Out of range","geometry":[
                           {"type":"Point","coordinates":[200,95],"date":"2026-11-08T10:00:00Z"}]},
                          {"title":"Missing id","geometry":[
                           {"type":"Point","coordinates":[12,34],"date":"2026-11-08T10:00:00Z"}]}
                        ]}
                        """);
        when(events.findBySourceAndExternalId("EONET", "EONET_1")).thenReturn(Optional.empty());
        when(events.findBySourceAndExternalId("EONET", "EONET_2")).thenReturn(Optional.empty());
        when(events.save(any(DisasterEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        NasaService service = new NasaService(http, events, mock(PowerDailyRepo.class),
                "", "VIIRS_NOAA21_NRT", "68,6,98,37.5", "-180,-90,180,90");

        assertEquals(2, service.syncEonet("open", 30));

        var saved = org.mockito.ArgumentCaptor.forClass(DisasterEvent.class);
        verify(events, org.mockito.Mockito.times(2)).save(saved.capture());
        DisasterEvent point = saved.getAllValues().get(0);
        assertEquals("EONET", point.source);
        assertEquals("EONET_1", point.externalId);
        assertEquals("Flood near Kolkata", point.title);
        assertEquals("floods", point.category);
        assertEquals(22.57, point.lat);
        assertEquals(88.36, point.lon);
        assertEquals(Instant.parse("2026-11-08T10:00:00Z"), point.eventTime);
        assertEquals("open", point.status);
        assertEquals(3.5, point.magnitude);
        assertEquals("Observed flooding", point.description);
        assertEquals("https://example.test/flood.jpg", point.imageUrl);

        DisasterEvent polygon = saved.getAllValues().get(1);
        assertEquals("EONET_2", polygon.externalId);
        assertEquals(21.6, polygon.lat, 0.0001);
        assertEquals(11.6, polygon.lon, 0.0001);
        assertEquals("closed", polygon.status);
        assertNull(polygon.magnitude);
    }

    @Test
    void updatesExistingEonetEventWithoutCountingItAsNew() throws Exception {
        ApiClient http = mock(ApiClient.class);
        DisasterEventRepo events = mock(DisasterEventRepo.class);
        when(http.getJson(any())).thenReturn("""
                {"events":[{"id":"EONET_4","title":"Updated title","categories":[{"id":"earthquakes"}],
                "geometry":[{"type":"Point","coordinates":[-71.2,42.3],"date":"2026-11-08T10:00:00Z"}]}]}
                """);
        DisasterEvent existing = new DisasterEvent();
        existing.source = "EONET";
        existing.externalId = "EONET_4";
        when(events.findBySourceAndExternalId("EONET", "EONET_4")).thenReturn(Optional.of(existing));
        when(events.save(any(DisasterEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        NasaService service = new NasaService(http, events, mock(PowerDailyRepo.class),
                "", "VIIRS_NOAA21_NRT", "68,6,98,37.5", "-180,-90,180,90");

        assertEquals(0, service.syncEonet("open", 30));
        assertEquals("Updated title", existing.title);
        assertEquals("earthquakes", existing.category);
        assertEquals(42.3, existing.lat);
        assertEquals(-71.2, existing.lon);
    }

    @Test
    void rejectsUnexpectedEonetResponseShapeSoSyncIsNotReportedAsSuccessful() {
        ApiClient http = mock(ApiClient.class);
        DisasterEventRepo events = mock(DisasterEventRepo.class);
        when(http.getJson(any())).thenReturn("{\"error\":\"service unavailable\"}");
        NasaService service = new NasaService(http, events, mock(PowerDailyRepo.class),
                "", "VIIRS_NOAA21_NRT", "68,6,98,37.5", "-180,-90,180,90");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.syncEonet("open", 30));

        assertEquals("EONET returned an unexpected event-list response", error.getMessage());
        verify(events, never()).save(any(DisasterEvent.class));
    }
}
