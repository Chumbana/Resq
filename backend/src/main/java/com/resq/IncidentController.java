package com.resq;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validator;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {
    static final List<String> TYPES = List.of("flood", "cyclone", "landslide", "earthquake", "fire");

    private final IncidentRepo incidents;
    private final Auth auth;
    private final Allocator allocator;
    private final Dto dto;
    private final IncidentService incidentService;
    private final FileStorageService files;
    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final LiveUpdateService live;

    public IncidentController(IncidentRepo incidents, Auth auth, Allocator allocator, Dto dto,
                              IncidentService incidentService, FileStorageService files,
                              ObjectMapper objectMapper, Validator validator, LiveUpdateService live) {
        this.incidents = incidents;
        this.auth = auth;
        this.allocator = allocator;
        this.dto = dto;
        this.incidentService = incidentService;
        this.files = files;
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.live = live;
    }

    /** Authenticated user report, or anonymous community report when no Bearer token is sent. */
    @PostMapping
    public Map<String, Object> create(@RequestHeader(value = "Authorization", required = false) String h,
                                      @Valid @RequestBody Requests.IncidentIn in) {
        validateType(in.type());
        User user = auth.optional(h);
        if (user != null && !user.role.equals("user") && !user.role.equals("admin")) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only citizen accounts submit reports here"
            );
        }

        Map<String, Object> created = incidentService.createReport(user, in, null);
        Incident i = (Incident) created.get("incident");

        // AI severity/needs are already on the incident; allocate available NGO resources.
        Allocator.Result allocation = allocator.allocate(i, null);
        live.incidentChanged(i.reporterId);
        allocation.tasks().forEach(task -> live.taskChanged(task.ngoId));

        Map<String, Object> out = dto.incident(i);
        out.put("duplicate_candidates", created.get("duplicate_candidates"));
        out.put("tasks", allocation.tasks().stream().map(dto::task).collect(Collectors.toList()));
        out.put("shortfall", allocation.shortfall());
        out.put("allocation_explanation", allocation.explanation());
        return out;
    }

    @PostMapping(value = "/with-photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> createWithPhoto(
            @RequestHeader(value = "Authorization", required = false) String h,
            @RequestPart("photo") MultipartFile photo,
            @RequestPart("data") String dataJson) throws Exception {

        Requests.IncidentIn in = objectMapper.readValue(dataJson, Requests.IncidentIn.class);
        validateIncident(in);
        validateType(in.type());

        User user = auth.optional(h);
        String path = files.storeReportMedia(photo);
        Map<String, Object> created = incidentService.createReport(user, in, path);
        Incident i = (Incident) created.get("incident");

        // Run the same automatic allocation for reports that include a photo.
        Allocator.Result allocation = allocator.allocate(i, null);
        live.incidentChanged(i.reporterId);
        allocation.tasks().forEach(task -> live.taskChanged(task.ngoId));

        Map<String, Object> out = dto.incident(i);
        out.put("duplicate_candidates", created.get("duplicate_candidates"));
        out.put("tasks", allocation.tasks().stream().map(dto::task).collect(Collectors.toList()));
        out.put("shortfall", allocation.shortfall());
        out.put("allocation_explanation", allocation.explanation());
        return out;
    }

    @GetMapping
    public List<Map<String, Object>> list(
            @RequestHeader(value = "Authorization", required = false) String h,
            @RequestParam(required = false) String status) {
        User user = auth.require(h);
        List<Incident> rows;

        if (user.role.equals("user")) {
            rows = incidents.findByReporterIdOrderByCreatedAtDesc(user.id);
        } else if (status != null && !status.isBlank()) {
            rows = incidents.findByStatusOrderBySeverityScoreDesc(status);
        } else {
            rows = incidents.findAllByOrderBySeverityScoreDesc();
        }

        return rows.stream().map(dto::incident).collect(Collectors.toList());
    }

    @GetMapping("/{id}/media")
    public ResponseEntity<byte[]> reportMedia(
            @RequestHeader(value = "Authorization", required = false) String h,
            @PathVariable Long id) {
        User caller = auth.require(h);
        Incident incident = incidents.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Incident not found"));

        if (!"admin".equals(caller.role)
                && !("user".equals(caller.role)
                        && Objects.equals(caller.id, incident.reporterId))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You cannot view this evidence");
        }

        FileStorageService.StoredReportMedia media =
                files.readReportMedia(incident.imagePath);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(media.mimeType()))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(media.content());
    }

    @PostMapping("/{id}/allocate")
    public Map<String, Object> allocate(
            @RequestHeader(value = "Authorization", required = false) String h,
            @PathVariable Long id,
            @RequestParam(required = false) String overrideReason) {
        auth.require(h, "admin");

        Incident inc = incidents.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Incident not found"
                ));

        if (!inc.status.equals("open")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "This incident is already assigned"
            );
        }

        Allocator.Result r = allocator.allocate(inc, overrideReason);
        live.incidentChanged(inc.reporterId);
        r.tasks().forEach(task -> live.taskChanged(task.ngoId));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("incident", dto.incident(inc));
        out.put("tasks", r.tasks().stream().map(dto::task).collect(Collectors.toList()));
        out.put("shortfall", r.shortfall());
        out.put("explanation", r.explanation());
        return out;
    }

    private void validateType(String type) {
        if (type == null || !TYPES.contains(type.trim().toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "type must be one of " + TYPES
            );
        }
    }

    private void validateIncident(Requests.IncidentIn in) {
        Set<ConstraintViolation<Requests.IncidentIn>> violations = validator.validate(in);

        if (!violations.isEmpty()) {
            String detail = violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .distinct()
                    .collect(Collectors.joining("; "));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
        }
    }
}