package com.resq;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.Validator;

class ReportMediaAccessTest {
    private static final String MEDIA_NAME = UUID.randomUUID() + ".png";
    private static final String MEDIA_PATH = "/uploads/reports/" + MEDIA_NAME;
    private static final byte[] MEDIA_BYTES = new byte[] {1, 2, 3};

    @TempDir
    Path uploadRoot;

    private IncidentRepo incidents;
    private Auth auth;
    private FileStorageService files;
    private IncidentController controller;

    @BeforeEach
    void setUp() {
        incidents = mock(IncidentRepo.class);
        auth = mock(Auth.class);
        files = new FileStorageService(uploadRoot.toString());
        controller = new IncidentController(
                incidents,
                auth,
                mock(Allocator.class),
                mock(Dto.class),
                mock(IncidentService.class),
                files,
                new ObjectMapper(),
                mock(Validator.class),
                mock(LiveUpdateService.class));
    }

    @Test
    void authenticatedReporterCanRetrieveMediaWithoutCaching() throws Exception {
        User reporter = user(11L, "user");
        Incident incident = incident(11L, MEDIA_PATH);
        when(auth.require("Bearer reporter")).thenReturn(reporter);
        when(incidents.findById(incident.id)).thenReturn(java.util.Optional.of(incident));
        writeMedia();

        var response = controller.reportMedia("Bearer reporter", incident.id);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("image/png", response.getHeaders().getContentType().toString());
        assertEquals("no-store", response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL));
        assertArrayEquals(MEDIA_BYTES, response.getBody());
    }

    @Test
    void unrelatedUserCannotRetrieveReportMedia() {
        User otherUser = user(12L, "user");
        Incident incident = incident(11L, MEDIA_PATH);
        when(auth.require("Bearer other")).thenReturn(otherUser);
        when(incidents.findById(incident.id)).thenReturn(java.util.Optional.of(incident));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.reportMedia("Bearer other", incident.id));

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
    }

    @Test
    void anonymousReportMediaIsAvailableOnlyToAdmin() throws Exception {
        Incident incident = incident(null, MEDIA_PATH);
        when(incidents.findById(incident.id)).thenReturn(java.util.Optional.of(incident));
        when(auth.require("Bearer user")).thenReturn(user(11L, "user"));
        when(auth.require("Bearer admin")).thenReturn(user(1L, "admin"));
        writeMedia();

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.reportMedia("Bearer user", incident.id));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());

        var response = controller.reportMedia("Bearer admin", incident.id);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(MEDIA_BYTES, response.getBody());
    }

    @Test
    void missingMediaReturnsNotFound() {
        Incident incident = incident(11L, MEDIA_PATH);
        when(auth.require("Bearer reporter")).thenReturn(user(11L, "user"));
        when(incidents.findById(incident.id)).thenReturn(java.util.Optional.of(incident));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.reportMedia("Bearer reporter", incident.id));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void mediaResolverRejectsTraversalAndUnexpectedStoredPaths() {
        assertNotFound(() -> files.readReportMedia("/uploads/reports/../secret.png"));
        assertNotFound(() -> files.readReportMedia("/other/reports/" + MEDIA_NAME));
        assertNotFound(() -> files.readReportMedia("/uploads/reports/" + UUID.randomUUID() + ".txt"));
    }

    @Test
    void webConfigDoesNotRegisterPublicUploadResources() {
        boolean registersResourceHandlers = java.util.Arrays.stream(WebConfig.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("addResourceHandlers"));

        org.junit.jupiter.api.Assertions.assertFalse(registersResourceHandlers);
    }

    private void writeMedia() throws Exception {
        Files.write(uploadRoot.resolve("reports").resolve(MEDIA_NAME), MEDIA_BYTES);
    }

    private Incident incident(Long reporterId, String imagePath) {
        Incident incident = new Incident();
        incident.id = 42L;
        incident.reporterId = reporterId;
        incident.imagePath = imagePath;
        return incident;
    }

    private User user(Long id, String role) {
        User user = new User();
        user.id = id;
        user.role = role;
        return user;
    }

    private void assertNotFound(Runnable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }
}
