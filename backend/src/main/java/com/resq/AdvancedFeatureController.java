package com.resq;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/advanced")
public class AdvancedFeatureController {
    private final Auth auth;
    private final UserRepo users;
    private final DisasterEventRepo nasa;
    private final SachetAlertService sachet;
    private final RegionSubscriptionRepo regions;
    private final FeatureRecordRepo records;
    private final IncidentRepo incidents;
    private final ObjectMapper json;
    private final PrivateMediaStorageService media;
    private final MediaAuthenticityService verifier;

    public AdvancedFeatureController(
            Auth auth,
            UserRepo users,
            DisasterEventRepo nasa,
            SachetAlertService sachet,
            RegionSubscriptionRepo regions,
            FeatureRecordRepo records,
            IncidentRepo incidents,
            ObjectMapper json,
            PrivateMediaStorageService media,
            MediaAuthenticityService verifier) {
        this.auth = auth;
        this.users = users;
        this.nasa = nasa;
        this.sachet = sachet;
        this.regions = regions;
        this.records = records;
        this.incidents = incidents;
        this.json = json;
        this.media = media;
        this.verifier = verifier;
    }

    @GetMapping("/alerts")
    public Map<String, Object> alerts(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User caller = auth.require(header);
        List<RegionSubscription> subscriptions =
            caller.role.equals("admin")
                ? List.of()
                : regions.findByUserIdOrderByCreatedAtDesc(caller.id);

        Instant cutoff = Instant.now().minus(Duration.ofDays(30));

        List<Map<String, Object>> nasaEvents =
            nasa.findByEventTimeAfterOrderByEventTimeDesc(cutoff)
                .stream()
                .filter(event -> caller.role.equals("admin")
                    || subscriptions.stream().anyMatch(subscription ->
                        event.lat != null
                            && event.lon != null
                            && Allocator.haversine(
                                subscription.latitude,
                                subscription.longitude,
                                event.lat,
                                event.lon
                            ) <= subscription.radiusKm))
                .map(event -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", event.externalId);
                    row.put("source", event.source);
                    row.put("title", event.title);
                    row.put("hazard", event.category);
                    row.put("latitude", event.lat);
                    row.put("longitude", event.lon);
                    row.put("location_name", event.locationName);
                    row.put("observed_at",
                        event.eventTime == null ? null : event.eventTime.toString());
                    row.put("source_url", event.url);
                    return row;
                })
                .toList();

        List<Map<String, Object>> sachetAlerts = new ArrayList<>();

        if (caller.role.equals("admin")) {
            sachetAlerts.addAll(sachet.allActiveAlerts());
        } else {
            Set<String> seenAlertIds = new LinkedHashSet<>();

            for (RegionSubscription subscription : subscriptions) {
                Map<String, Object> result = sachet.forLocation(
                    subscription.latitude,
                    subscription.longitude
                );

                Object matches = result.get("matching_alerts");
                if (!(matches instanceof List<?> matchingRows)) {
                    continue;
                }

                for (Object item : matchingRows) {
                    if (!(item instanceof Map<?, ?> sourceRow)) {
                        continue;
                    }

                    Map<String, Object> alert = new LinkedHashMap<>();
                    sourceRow.forEach((key, value) ->
                        alert.put(String.valueOf(key), value));

                    String id = String.valueOf(alert.getOrDefault("id", ""));
                    if (!id.isBlank() && seenAlertIds.add(id)) {
                        alert.put("subscription_region", subscription.regionLabel);
                        sachetAlerts.add(alert);
                    }
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nasa_observations", nasaEvents);
        result.put("official_sachet_alerts", sachetAlerts);
        result.put("updated_at", Instant.now().toString());
        if (caller.role.equals("admin")) {
            result.putAll(sachet.globalFeedStatus());
        }
        result.put(
            "note",
            "NASA records are observations, not official warnings. Sachet records are official alerts."
        );
        return result;
    }

    @PostMapping("/alerts/refresh")
    public Map<String, Object> refreshAlerts(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header, "admin");
        sachet.refresh();
        return alerts(header);
    }

    @GetMapping("/ngos")
    public List<Map<String, Object>> ngos(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header);

        return users.findByRole("ngo")
            .stream()
            .map(ngo -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", ngo.id);
                row.put("name", ngo.orgName == null ? ngo.name : ngo.orgName);
                row.put(
                    "region",
                    ngo.locationName == null || ngo.locationName.isBlank()
                        ? "Region not set"
                        : ngo.locationName
                );
                row.put("location_name", ngo.locationName);
                row.put("latitude", ngo.lat);
                row.put("longitude", ngo.lon);
                return row;
            })
            .toList();
    }

    @PostMapping("/vehicles")
    public Map<String, Object> addVehicle(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody Map<String, Object> body) {
        User ngo = auth.require(header, "ngo");
        String type = required(body, "type");

        if (!List.of("ambulance", "fire_truck").contains(type)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Vehicle type must be ambulance or fire_truck"
            );
        }

        FeatureRecord row = record("vehicle", ngo.id, null, body);
        row.latitude = number(body.get("latitude")).doubleValue();
        row.longitude = number(body.get("longitude")).doubleValue();
        row.locationName = optionalLocationName(body);
        row.status = "available";
        return view(records.save(row));
    }

    @GetMapping("/vehicles")
    public List<Map<String, Object>> vehicles(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User caller = auth.require(header);

        List<FeatureRecord> rows;
        if (caller.role.equals("admin") || caller.role.equals("user")) {
            rows = records.findByKindOrderByCreatedAtDesc("vehicle");
        } else {
            rows = records.findByKindAndOwnerIdOrderByCreatedAtDesc(
                "vehicle", caller.id
            );
        }

        return rows.stream().map(this::view).toList();
    }

    @PatchMapping("/vehicles/{id}/status")
    public Map<String, Object> vehicleStatus(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        User caller = auth.require(header, "ngo", "admin");
        FeatureRecord row = get(id, "vehicle");

        if (!caller.role.equals("admin") && !caller.id.equals(row.ownerId)) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "This vehicle belongs to another NGO"
            );
        }

        String status = body.get("status");
        if (!List.of("available", "assigned", "maintenance", "unavailable")
                .contains(status)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Invalid vehicle status"
            );
        }

        row.status = status;
        row.updatedAt = Instant.now();
        return view(records.save(row));
    }

    @PostMapping("/donations")
    public Map<String, Object> pledgeDonation(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody Map<String, Object> body) {
        User donor = auth.require(header, "user");
        Long ngoId = number(body.get("ngo_id")).longValue();

        User ngo = users.findById(ngoId)
            .filter(user -> "ngo".equals(user.role))
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "NGO not found"
            ));

        String item = required(body, "item");
        int quantity = number(body.get("quantity")).intValue();

        if (quantity < 1) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Quantity must be greater than zero"
            );
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("item", item);
        payload.put("quantity", quantity);
        payload.put("note", String.valueOf(body.getOrDefault("note", "")));

        FeatureRecord row = record("donation", donor.id, ngo.id, payload);
        row.status = "pledged";
        return view(records.save(row));
    }

    @GetMapping("/donations")
    public List<Map<String, Object>> donations(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User caller = auth.require(header);

        List<FeatureRecord> rows;
        if (caller.role.equals("admin")) {
            rows = records.findByKindOrderByCreatedAtDesc("donation");
        } else if (caller.role.equals("ngo")) {
            rows = records.findByKindAndTargetIdOrderByCreatedAtDesc(
                "donation", caller.id
            );
        } else {
            rows = records.findByKindAndOwnerIdOrderByCreatedAtDesc(
                "donation", caller.id
            );
        }

        return rows.stream().map(this::view).toList();
    }

    @PatchMapping("/donations/{id}/status")
    public Map<String, Object> donationStatus(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        User caller = auth.require(header, "ngo", "admin");
        FeatureRecord row = get(id, "donation");

        if (!caller.role.equals("admin") && !caller.id.equals(row.targetId)) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Only the selected NGO can update this donation"
            );
        }

        String status = body.get("status");
        if (!List.of("accepted", "rejected", "in_transit", "received")
                .contains(status)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Invalid donation status"
            );
        }

        row.status = status;
        row.updatedAt = Instant.now();
        return view(records.save(row));
    }

    @PostMapping("/impact-assessments")
    public Map<String, Object> addImpactAssessment(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody Map<String, Object> body) {
        User admin = auth.require(header, "admin");
        Long incidentId = number(body.get("incident_id")).longValue();

        if (!incidents.existsById(incidentId)) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Incident not found"
            );
        }

        FeatureRecord row = record("impact", admin.id, incidentId, body);
        row.status = Boolean.TRUE.equals(body.get("verified"))
            ? "verified"
            : "pending_review";
        row.sourceUrl = String.valueOf(body.getOrDefault("source_url", ""));
        return view(records.save(row));
    }

    @GetMapping("/impact-assessments")
    public List<Map<String, Object>> impactAssessments(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header);
        return records.findByKindOrderByCreatedAtDesc("impact")
            .stream()
            .map(this::view)
            .toList();
    }

    @PatchMapping("/impact-assessments/{id}/verify")
    public Map<String, Object> verifyImpactAssessment(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        auth.require(header, "admin");
        FeatureRecord row = get(id, "impact");

        row.status = "verified";
        row.updatedAt = Instant.now();

        Map<String, Object> payload = readPayload(row);
        payload.put(
            "verified_by_admin_reason",
            body.getOrDefault("reason", "")
        );
        row.payloadJson = write(payload);

        return view(records.save(row));
    }

    @PostMapping("/risk-regions")
    public Map<String, Object> addRiskRegion(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody Map<String, Object> body) {
        auth.require(header, "admin");

        if (!body.containsKey("geojson") || !body.containsKey("risk_level")) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "GeoJSON and risk_level are required"
            );
        }

        FeatureRecord row = record("risk_region", null, null, body);
        row.regionLabel = String.valueOf(body.getOrDefault("region", "Unknown"));
        row.status = String.valueOf(body.get("risk_level"));
        row.sourceUrl = String.valueOf(body.getOrDefault("source_url", ""));
        return view(records.save(row));
    }

    @GetMapping("/risk-regions")
    public List<Map<String, Object>> riskRegions(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header);
        return records.findByKindOrderByCreatedAtDesc("risk_region")
            .stream()
            .map(this::view)
            .toList();
    }

    @PostMapping("/hospitals")
    public Map<String, Object> addHospital(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestBody Map<String, Object> body) {
        auth.require(header, "admin");

        FeatureRecord row = record("hospital", null, null, body);
        row.regionLabel = required(body, "name");
        row.latitude = number(body.get("latitude")).doubleValue();
        row.longitude = number(body.get("longitude")).doubleValue();
        row.locationName = optionalLocationName(body);
        row.status = "needs_verification";
        return view(records.save(row));
    }

    @GetMapping("/hospitals")
    public List<Map<String, Object>> hospitals(
            @RequestHeader(value = "Authorization", required = false) String header,
            @RequestParam double latitude,
            @RequestParam double longitude,
            @RequestParam(defaultValue = "50") double km) {
        auth.require(header);

        return records.findByKindOrderByCreatedAtDesc("hospital")
            .stream()
            .filter(row -> row.latitude != null && row.longitude != null)
            .filter(row -> Allocator.haversine(
                latitude, longitude, row.latitude, row.longitude
            ) <= km)
            .sorted(Comparator.comparingDouble(row -> Allocator.haversine(
                latitude, longitude, row.latitude, row.longitude
            )))
            .map(this::view)
            .toList();
    }

    @PostMapping(
        value = "/incidents/{incidentId}/media",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public Map<String, Object> uploadMedia(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long incidentId,
            @RequestPart("file") org.springframework.web.multipart.MultipartFile file) {
        User caller = auth.require(header);
        Incident incident = incidents.findById(incidentId)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Incident not found"
            ));

        if (!caller.role.equals("admin")
                && !caller.id.equals(incident.reporterId)) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "You cannot attach evidence to this incident"
            );
        }

        PrivateMediaStorageService.Stored stored = media.store(file);
        Map<String, Object> analysis = verifier.analyze(stored);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("storage_key", stored.key());
        payload.put("mime", stored.mime());
        payload.put("bytes", stored.bytes());
        payload.put("sha256", stored.sha256());
        payload.put("analysis", analysis);

        FeatureRecord row = record("media", caller.id, null, payload);
        row.incidentId = incidentId;
        row.status = String.valueOf(
            analysis.getOrDefault("status", "inconclusive")
        );

        return view(records.save(row));
    }

    @GetMapping("/incidents/{incidentId}/media")
    public List<Map<String, Object>> incidentMedia(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long incidentId) {
        User caller = auth.require(header);
        Incident incident = incidents.findById(incidentId)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Incident not found"
            ));

        if (!caller.role.equals("admin")
                && !caller.id.equals(incident.reporterId)) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "You cannot view this evidence"
            );
        }

        return records.findByKindAndIncidentIdOrderByCreatedAtDesc(
                "media", incidentId
            )
            .stream()
            .map(this::view)
            .toList();
    }

    @GetMapping("/media/{id}/file")
    public ResponseEntity<byte[]> mediaFile(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id) {
        User caller = auth.require(header);
        FeatureRecord row = get(id, "media");

        Incident incident = incidents.findById(row.incidentId)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Incident not found"
            ));

        if (!caller.role.equals("admin")
                && !caller.id.equals(incident.reporterId)) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "You cannot view this evidence"
            );
        }

        Map<String, Object> payload = readPayload(row);
        String storageKey = String.valueOf(payload.get("storage_key"));
        String mime = String.valueOf(
            payload.getOrDefault("mime", "application/octet-stream")
        );

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(mime))
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(media.read(storageKey));
    }

    @GetMapping("/insights")
    public Map<String, Object> insights(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header);

        List<FeatureRecord> allImpacts =
            records.findByKindOrderByCreatedAtDesc("impact");

        List<FeatureRecord> verifiedImpacts = allImpacts.stream()
            .filter(row -> "verified".equals(row.status))
            .toList();

        Map<String, Long> totals = new LinkedHashMap<>();
        for (String field : List.of(
                "deaths",
                "injured",
                "missing",
                "displaced",
                "people_affected",
                "homes_damaged",
                "homes_destroyed",
                "roads_damaged",
                "estimated_loss_inr")) {
            totals.put(
                field,
                verifiedImpacts.stream()
                    .mapToLong(row -> payloadNumber(row, field))
                    .sum()
            );
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("verified_impact_reports", verifiedImpacts.size());
        result.put(
            "pending_impact_reports",
            allImpacts.size() - verifiedImpacts.size()
        );
        result.put("verified_totals", totals);
        result.put(
            "live_open_incidents",
            incidents.countByStatusIn(List.of("open", "assigned", "in_progress"))
        );
        result.put("as_of", Instant.now().toString());
        result.put(
            "note",
            "Impact totals use only verified reports. NASA observations and Sachet alerts are not loss records."
        );
        return result;
    }

    private FeatureRecord record(
            String kind, Long ownerId, Long targetId, Object payload) {
        FeatureRecord row = new FeatureRecord();
        row.kind = kind;
        row.ownerId = ownerId;
        row.targetId = targetId;
        row.payloadJson = write(payload);
        return row;
    }

    private FeatureRecord get(Long id, String kind) {
        return records.findByIdAndKind(id, kind)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Record not found"
            ));
    }

    private Map<String, Object> view(FeatureRecord row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", row.id);
        result.put("kind", row.kind);
        result.put("owner_id", row.ownerId);
        result.put("target_id", row.targetId);
        result.put("incident_id", row.incidentId);
        result.put("region", row.regionLabel);
        result.put("latitude", row.latitude);
        result.put("longitude", row.longitude);
        result.put("location_name", row.locationName);
        result.put("status", row.status);
        result.put("source_url", row.sourceUrl);
        result.put(
            "created_at",
            row.createdAt == null ? null : row.createdAt.toString()
        );
        result.put("data", readPayload(row));
        return result;
    }

    private Map<String, Object> readPayload(FeatureRecord row) {
        try {
            return json.readValue(
                row.payloadJson,
                new TypeReference<Map<String, Object>>() {}
            );
        } catch (Exception error) {
            return new LinkedHashMap<>();
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalStateException("Could not encode feature data", error);
        }
    }

    private static String required(Map<String, Object> body, String key) {
        String value = String.valueOf(body.getOrDefault(key, "")).trim();
        if (value.isBlank()) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, key + " is required"
            );
        }
        return value;
    }

    private static String optionalLocationName(Map<String, Object> body) {
        Object value = body.get("location_name");
        if (!(value instanceof String name) || name.isBlank()) return null;
        if (name.length() > 255) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "location_name must not exceed 255 characters"
            );
        }
        return name.trim();
    }

    private static Number number(Object value) {
        if (value instanceof Number number) {
            return number;
        }

        try {
            return Double.valueOf(String.valueOf(value));
        } catch (Exception error) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "A numeric value is required"
            );
        }
    }

    private long payloadNumber(FeatureRecord row, String field) {
        Object value = readPayload(row).get(field);
        return value instanceof Number number ? number.longValue() : 0L;
    }
}