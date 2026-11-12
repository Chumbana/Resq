package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AdvancedFeatureAlertsTest {
    @Test
    void adminAlertsExposeSuccessfulSachetRefreshMetadata() {
        Auth auth = mock(Auth.class);
        User admin = new User();
        admin.role = "admin";
        admin.id = 1L;
        when(auth.require("Bearer admin")).thenReturn(admin);

        SachetAlertService sachet = mock(SachetAlertService.class);
        when(sachet.allActiveAlerts()).thenReturn(List.of());
        when(sachet.globalFeedStatus()).thenReturn(Map.of(
                "sachet_source", "NDMA Sachet CAP alert feed",
                "sachet_source_url", "https://sachet.ndma.gov.in/cap_public_website/rss/rss_india.xml",
                "sachet_refreshed_at", "2026-11-10T12:00:00Z",
                "sachet_stale", false));

        AdvancedFeatureController controller = controller(auth, sachet);
        Map<String, Object> response = controller.alerts("Bearer admin");

        assertEquals("2026-11-10T12:00:00Z", response.get("sachet_refreshed_at"));
        assertEquals(false, response.get("sachet_stale"));
        assertEquals(
                "https://sachet.ndma.gov.in/cap_public_website/rss/rss_india.xml",
                response.get("sachet_source_url"));
        assertEquals(List.of(), response.get("official_sachet_alerts"));
    }

    @Test
    void manualSachetRefreshRequiresAdminRole() {
        Auth auth = mock(Auth.class);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(auth).require("Bearer user", "admin");
        SachetAlertService sachet = mock(SachetAlertService.class);
        AdvancedFeatureController controller = controller(auth, sachet);

        assertThrows(ResponseStatusException.class, () -> controller.refreshAlerts("Bearer user"));
        verify(sachet, never()).refresh();
    }

    @Test
    void adminCanTriggerManualSachetRefresh() {
        Auth auth = mock(Auth.class);
        User admin = new User();
        admin.role = "admin";
        admin.id = 1L;
        when(auth.require("Bearer admin", "admin")).thenReturn(admin);
        when(auth.require("Bearer admin")).thenReturn(admin);
        SachetAlertService sachet = mock(SachetAlertService.class);
        when(sachet.allActiveAlerts()).thenReturn(List.of());
        when(sachet.globalFeedStatus()).thenReturn(Map.of(
                "sachet_refreshed_at", "2026-11-10T12:00:00Z",
                "sachet_stale", false));
        AdvancedFeatureController controller = controller(auth, sachet);

        Map<String, Object> response = controller.refreshAlerts("Bearer admin");

        verify(sachet).refresh();
        assertEquals("2026-11-10T12:00:00Z", response.get("sachet_refreshed_at"));
    }

    private static AdvancedFeatureController controller(Auth auth, SachetAlertService sachet) {
        DisasterEventRepo nasa = mock(DisasterEventRepo.class);
        when(nasa.findByEventTimeAfterOrderByEventTimeDesc(any(Instant.class))).thenReturn(List.of());
        return new AdvancedFeatureController(
                auth,
                mock(UserRepo.class),
                nasa,
                sachet,
                mock(RegionSubscriptionRepo.class),
                mock(FeatureRecordRepo.class),
                mock(IncidentRepo.class),
                new ObjectMapper(),
                mock(PrivateMediaStorageService.class),
                mock(MediaAuthenticityService.class));
    }
}
