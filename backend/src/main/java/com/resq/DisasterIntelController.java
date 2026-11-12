package com.resq;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Authenticated normalized disaster-event feed for the cross-role news dashboard. */
@RestController
@RequestMapping("/api/disaster-intel")
public class DisasterIntelController {
    private static final String AUTHORIZATION = "Authorization";
    private final Auth auth;
    private final DisasterEventRepo events;
    private final ProviderSyncStatusRepo syncStatuses;
    private final SyncJobs syncJobs;

    public DisasterIntelController(Auth auth, DisasterEventRepo events,
                                   ProviderSyncStatusRepo syncStatuses, SyncJobs syncJobs) {
        this.auth = auth;
        this.events = events;
        this.syncStatuses = syncStatuses;
        this.syncJobs = syncJobs;
    }

    @GetMapping("/events")
    public Map<String, Object> listEvents(
            @RequestHeader(value = AUTHORIZATION, required = false) String authorization,
            @RequestParam(defaultValue = "365") int days,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String district) {
        auth.require(authorization);
        if (days < 1 || days > 3650) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days must be between 1 and 3650");
        }

        Instant fromTime = (from == null ? Instant.now().minus(Duration.ofDays(days))
                : from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Instant toTime = to == null ? null : to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        String normalizedType = normalize(type);
        String normalizedStatus = normalize(status);
        String normalizedSeverity = normalize(severity);
        String normalizedState = normalize(state);
        String normalizedDistrict = normalize(district);

        List<Map<String, Object>> rows = events.findAll().stream()
                .filter(event -> "GDACS".equalsIgnoreCase(event.source) || "EONET".equalsIgnoreCase(event.source))
                .filter(event -> event.eventTime == null || !event.eventTime.isBefore(fromTime))
                .filter(event -> toTime == null || event.eventTime == null || event.eventTime.isBefore(toTime))
                .filter(event -> normalizedType.isEmpty()
                        || normalize(NasaService.ourType(event.category)).equals(normalizedType))
                .filter(event -> normalizedStatus.isEmpty()
                        || normalize(event.status).equals(normalizedStatus))
                .filter(event -> normalizedSeverity.isEmpty()
                        || normalize(event.officialAlertLevel).equals(normalizedSeverity))
                .filter(event -> containsLocation(event, normalizedState)
                        && containsLocation(event, normalizedDistrict))
                .sorted(Comparator.comparing((DisasterEvent event) -> event.eventTime,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(500)
                .map(DisasterIntelController::toDto)
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("events", rows);
        result.put("last_sync", syncStatuses.findAll().stream().collect(
                LinkedHashMap::new,
                (map, item) -> map.put(item.source, syncStatusDto(item)),
                LinkedHashMap::putAll));
        result.put("source_note", "Events are normalized from GDACS and NASA EONET. Official source alert levels are not AI risk scores.");
        return result;
    }

    @GetMapping("/sync-status")
    public List<Map<String, Object>> syncStatus(
            @RequestHeader(value = AUTHORIZATION, required = false) String authorization) {
        auth.require(authorization);
        return syncStatuses.findAll().stream().map(DisasterIntelController::syncStatusDto).toList();
    }

    @PostMapping("/refresh")
    public Map<String, Object> refresh(
            @RequestHeader(value = AUTHORIZATION, required = false) String authorization) {
        auth.require(authorization);
        return syncJobs.manualSync();
    }

    private static boolean containsLocation(DisasterEvent event, String value) {
        if (value.isEmpty()) return true;
        String location = event.affectedArea == null ? "" : event.affectedArea.toLowerCase(Locale.ROOT);
        String name = event.locationName == null ? "" : event.locationName.toLowerCase(Locale.ROOT);
        return location.contains(value) || name.contains(value);
    }

    private static Map<String, Object> toDto(DisasterEvent event) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", event.source + ":" + event.externalId);
        result.put("source", event.source);
        result.put("source_event_id", event.externalId);
        result.put("title", event.title);
        result.put("type", NasaService.ourType(event.category));
        result.put("event_time", event.eventTime);
        result.put("location", event.locationName);
        result.put("affected_area", event.affectedArea);
        result.put("latitude", event.lat);
        result.put("longitude", event.lon);
        result.put("status", event.status);
        result.put("official_alert_level", event.officialAlertLevel);
        result.put("official_alert_score", event.officialAlertScore);
        result.put("description", event.description);
        result.put("impact", event.impactSummary);
        result.put("magnitude", event.magnitude);
        result.put("source_url", event.url);
        result.put("image_url", event.imageUrl);
        result.put("source_updated_at", event.sourceUpdatedAt);
        result.put("last_synced_at", event.fetchedAt);
        result.put("risk_score", null);
        result.put("risk_score_note",
                "The current Python model is trained on synthetic incident inputs and does not support risk scoring for provider events.");
        return result;
    }

    private static Map<String, Object> syncStatusDto(ProviderSyncStatus item) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("source", item.source);
        result.put("last_attempt_at", item.lastAttemptAt);
        result.put("last_success_at", item.lastSuccessAt);
        result.put("last_error", item.lastError);
        result.put("records_updated", item.recordsUpdated);
        return result;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
