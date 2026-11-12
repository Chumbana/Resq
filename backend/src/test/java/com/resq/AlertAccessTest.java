package com.resq;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AlertAccessTest {
    private final Auth auth = mock(Auth.class);
    private final AlertRepo alerts = mock(AlertRepo.class);
    private final DisasterEventRepo nasa = mock(DisasterEventRepo.class);
    private final SachetAlertService sachet = mock(SachetAlertService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        User admin = user(1L, "admin");
        User citizen = user(2L, "user");
        User ngo = user(3L, "ngo");
        when(auth.require("Bearer admin")).thenReturn(admin);
        when(auth.require("Bearer citizen")).thenReturn(citizen);
        when(auth.require("Bearer ngo")).thenReturn(ngo);

        OpsController ops = new OpsController(
                auth, mock(Dto.class), mock(UserRepo.class), mock(IncidentRepo.class),
                mock(TaskRepo.class), mock(ResourceRepo.class), alerts, mock(HistoricalRepo.class),
                mock(Allocator.class), mock(MlClient.class), mock(LiveUpdateService.class));
                AdvancedFeatureController advanced = new AdvancedFeatureController(
                auth, mock(UserRepo.class), nasa, sachet, mock(RegionSubscriptionRepo.class),
                mock(FeatureRecordRepo.class), mock(IncidentRepo.class), new com.fasterxml.jackson.databind.ObjectMapper(),
                mock(PrivateMediaStorageService.class), mock(MediaAuthenticityService.class));
        SachetAlertController sachetController = new SachetAlertController(auth, sachet);
        mvc = MockMvcBuilders.standaloneSetup(ops, advanced, sachetController).build();
    }

    @Test
    void signedInRolesCanReadStoredAlertsIncludingAdmin() throws Exception {
        Alert alert = new Alert();
        alert.id = 42L;
        alert.message = "Official warning";
        alert.createdAt = Instant.parse("2026-11-01T08:00:00Z");
        when(alerts.findTop10ByOrderByCreatedAtDesc()).thenReturn(List.of(alert));

        for (String token : List.of("admin", "citizen", "ngo")) {
            mvc.perform(get("/api/alerts").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").value(42))
                    .andExpect(jsonPath("$[0].message").value("Official warning"));
        }
    }

    @Test
    void adminCanReadAllOfficialProviderAlerts() throws Exception {
        when(nasa.findByEventTimeAfterOrderByEventTimeDesc(any(Instant.class))).thenReturn(List.of());
        when(sachet.allActiveAlerts()).thenReturn(List.of(
                Map.of("id", "provider-alert-1", "source", "NDMA Sachet CAP alert feed")));

        mvc.perform(get("/api/advanced/alerts").header("Authorization", "Bearer admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.official_sachet_alerts[0].id").value("provider-alert-1"));
    }

    @Test
    void alertReadRoutesExposeNoUserFacingMutationMethods() throws Exception {
        for (String path : List.of("/api/alerts", "/api/advanced/alerts", "/api/admin/alerts")) {
            for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)) {
                mvc.perform(request(method, path)
                                .header("Authorization", "Bearer admin")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                        .andExpect(status().is4xxClientError());
            }
        }
    }

    @Test
    void adminCanStillQueryAutomatedProviderAlertsByLocation() throws Exception {
        when(sachet.forLocation(12.0, 77.0)).thenReturn(Map.of(
                "source", "NDMA Sachet CAP alert feed",
                "matching_alerts", List.of(Map.of("id", "provider-alert-2"))));

        mvc.perform(request(HttpMethod.POST, "/api/sachet/alerts/nearby")
                        .header("Authorization", "Bearer admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":12.0,\"longitude\":77.0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matching_alerts[0].id").value("provider-alert-2"));
    }

    private static User user(Long id, String role) {
        User user = new User();
        user.id = id;
        user.role = role;
        return user;
    }
}
