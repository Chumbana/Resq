package com.resq;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Authenticated endpoints for persisted external data, sync, geocoding, and routing. */
@RestController
@RequestMapping("/api/external")
public class ExternalDataController {
    private final Auth auth;
    private final ExternalDataService external;
    private final ExternalRecordRepo records;
    private final SyncCheckpointRepo checkpoints;

    public ExternalDataController(Auth auth, ExternalDataService external, ExternalRecordRepo records,
                                  SyncCheckpointRepo checkpoints) {
        this.auth = auth; this.external = external; this.records = records; this.checkpoints = checkpoints;
    }

    @PostMapping("/sync")
    public Map<String, Object> sync(@RequestHeader(value = "Authorization", required = false) String h) {
        auth.require(h, "admin");
        Map<String, Object> result = new LinkedHashMap<>(external.syncLive());
        try { result.put("powerHistoryNewRows", external.syncPower()); }
        catch (Exception e) { result.put("powerHistoryError", e.getMessage()); }
        return result;
    }

    @PostMapping("/backfill")
    public Map<String, Object> backfill(@RequestHeader(value = "Authorization", required = false) String h) {
        auth.require(h, "admin");
        return external.startTenYearBackfill();
    }

    @GetMapping("/backfill")
    public List<Map<String, Object>> backfillStatus(@RequestHeader(value = "Authorization", required = false) String h) {
        auth.require(h, "admin");
        return checkpoints.findAll().stream().map(c -> Map.<String, Object>of(
                "source", c.source, "next_date", c.nextDate.toString(), "end_date", c.endDate.toString(),
                "complete", c.nextDate.isAfter(c.endDate), "updated_at", c.updatedAt.toString())).toList();
    }

    @GetMapping("/records")
    public List<ExternalRecord> list(@RequestHeader(value = "Authorization", required = false) String h,
                                    @RequestParam(required = false) String source,
                                    @RequestParam(required = false) String type) {
        auth.require(h);
        if (source != null && !source.isBlank()) return records.findTop500BySourceOrderByFetchedAtDesc(source);
        if (type != null && !type.isBlank()) return records.findTop500ByRecordTypeOrderByFetchedAtDesc(type);
        return records.findAll().stream().sorted(Comparator.comparing((ExternalRecord r) -> r.fetchedAt).reversed()).limit(500).toList();
    }

    @GetMapping("/geocode")
    public JsonNode geocode(@RequestHeader(value = "Authorization", required = false) String h,
                            @RequestParam String address) {
        auth.require(h);
        if (address == null || address.isBlank() || address.length() > 300)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide an address up to 300 characters");
        try { return external.geocode(address); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage()); }
    }

    @GetMapping("/reverse")
    public JsonNode reverse(@RequestHeader(value = "Authorization", required = false) String h,
                            @RequestParam Double lat, @RequestParam Double lon) {
        auth.require(h);
        validateCoordinates(lat, lon);
        return external.reverse(lat, lon);
    }

    @GetMapping("/route")
    public JsonNode route(@RequestHeader(value = "Authorization", required = false) String h,
                          @RequestParam Double fromLat, @RequestParam Double fromLon,
                          @RequestParam Double toLat, @RequestParam Double toLon) {
        auth.require(h);
        validateCoordinates(fromLat, fromLon); validateCoordinates(toLat, toLon);
        try { return external.route(fromLat, fromLon, toLat, toLon); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage()); }
    }

    private void validateCoordinates(Double lat, Double lon) {
        if (lat == null || lon == null || lat < -90 || lat > 90 || lon < -180 || lon > 180)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid latitude/longitude");
    }
}
