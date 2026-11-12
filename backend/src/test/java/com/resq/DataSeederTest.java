package com.resq;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;

class DataSeederTest {
    @Test
    void skipsDemoAccountsWhenPasswordIsUnset() {
        UserRepo users = mock(UserRepo.class);
        ResourceRepo resources = mock(ResourceRepo.class);
        HistoricalRepo history = mock(HistoricalRepo.class);
        IncidentRepo incidents = mock(IncidentRepo.class);
        AlertRepo alerts = mock(AlertRepo.class);
        ShelterRepo shelters = mock(ShelterRepo.class);
        RoadHazardRepo roadHazards = mock(RoadHazardRepo.class);
        Auth auth = mock(Auth.class);
        MlClient ml = mock(MlClient.class);
        when(shelters.count()).thenReturn(1L);
        when(roadHazards.count()).thenReturn(1L);
        when(users.count()).thenReturn(0L);

        DataSeeder seeder = new DataSeeder(users, resources, history, incidents, alerts, shelters,
                roadHazards, auth, ml, "");
        seeder.run(mock(ApplicationArguments.class));

        verify(users, never()).save(org.mockito.ArgumentMatchers.any(User.class));
        verifyNoInteractions(auth);
    }

    @Test
    void leavesExistingDatabaseUsersUnchanged() {
        UserRepo users = mock(UserRepo.class);
        ResourceRepo resources = mock(ResourceRepo.class);
        HistoricalRepo history = mock(HistoricalRepo.class);
        IncidentRepo incidents = mock(IncidentRepo.class);
        AlertRepo alerts = mock(AlertRepo.class);
        ShelterRepo shelters = mock(ShelterRepo.class);
        RoadHazardRepo roadHazards = mock(RoadHazardRepo.class);
        Auth auth = mock(Auth.class);
        MlClient ml = mock(MlClient.class);
        when(shelters.count()).thenReturn(1L);
        when(roadHazards.count()).thenReturn(1L);
        when(users.count()).thenReturn(1L);

        DataSeeder seeder = new DataSeeder(users, resources, history, incidents, alerts, shelters,
                roadHazards, auth, ml, null);
        seeder.run(mock(ApplicationArguments.class));

        verify(users, never()).save(org.mockito.ArgumentMatchers.any(User.class));
        verifyNoInteractions(auth);
    }
}
