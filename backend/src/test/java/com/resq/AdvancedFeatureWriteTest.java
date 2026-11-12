package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdvancedFeatureWriteTest {
    private final Auth auth = mock(Auth.class);
    private final UserRepo users = mock(UserRepo.class);
    private final FeatureRecordRepo records = mock(FeatureRecordRepo.class);
    private AdvancedFeatureController controller;
    private User ngo;
    private User citizen;

    @BeforeEach
    void setUp() {
        ngo = user(11L, "ngo");
        citizen = user(22L, "user");
        when(auth.require("Bearer ngo", "ngo")).thenReturn(ngo);
        when(auth.require("Bearer citizen", "user")).thenReturn(citizen);
        when(users.findById(ngo.id)).thenReturn(Optional.of(ngo));
        when(records.save(any(FeatureRecord.class))).thenAnswer(invocation -> {
            FeatureRecord record = invocation.getArgument(0);
            record.id = 1L;
            return record;
        });
        controller = new AdvancedFeatureController(
                auth, users, mock(DisasterEventRepo.class), mock(SachetAlertService.class),
                mock(RegionSubscriptionRepo.class), records, mock(IncidentRepo.class),
                new ObjectMapper(), mock(PrivateMediaStorageService.class),
                mock(MediaAuthenticityService.class));
    }

    @Test
    void vehicleRegistrationSavesLocationAndReturnsAvailableVehicle() {
        Map<String, Object> response = controller.addVehicle("Bearer ngo", Map.of(
                "type", "ambulance",
                "latitude", 22.57,
                "longitude", 88.36,
                "location_name", " Kolkata "));

        assertEquals(1L, response.get("id"));
        assertEquals("available", response.get("status"));
        assertEquals("Kolkata", response.get("location_name"));
        assertEquals(11L, response.get("owner_id"));
    }

    @Test
    void citizenDonationIsSavedForTheSelectedNgo() {
        Map<String, Object> response = controller.pledgeDonation("Bearer citizen", Map.of(
                "ngo_id", 11,
                "item", "medical kits",
                "quantity", 5,
                "note", "For flood relief"));

        assertEquals(1L, response.get("id"));
        assertEquals("pledged", response.get("status"));
        assertEquals(22L, response.get("owner_id"));
        assertEquals(11L, response.get("target_id"));
        assertEquals("medical kits", ((Map<?, ?>) response.get("data")).get("item"));
    }

    private static User user(Long id, String role) {
        User user = new User();
        user.id = id;
        user.role = role;
        return user;
    }
}
