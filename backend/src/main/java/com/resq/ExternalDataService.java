package com.resq;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Fetches official public data, persists raw payloads, and provides geocoding/routing helpers. */
@Service
public class ExternalDataService {
    private final ExternalRecordRepo records;
    private final SyncCheckpointRepo checkpoints;
    private final ObjectMapper json;
    private final RestTemplate http = new RestTemplate();
    private final String firmsKey;
    private final String firmsSensor;
    private final String powerLatitude;
    private final String powerLongitude;
    private final String osmUserAgent;
    private long lastGeocodeCall;

    public ExternalDataService(ExternalRecordRepo records, SyncCheckpointRepo checkpoints, ObjectMapper json,
            @Value("${resq.firms.map-key:}") String firmsKey,
            @Value("${resq.firms.sensor:VIIRS_NOAA21_NRT}") String firmsSensor,
            @Value("${resq.power.latitude:22.5726}") String powerLatitude,
            @Value("${resq.power.longitude:88.3639}") String powerLongitude,
            @Value("${resq.osm.user-agent:ResQNetwork/1.0}") String osmUserAgent) {
        this.records = records; this.checkpoints = checkpoints; this.json = json;
        this.firmsKey = firmsKey; this.firmsSensor = firmsSensor;
        this.powerLatitude = powerLatitude; this.powerLongitude = powerLongitude;
        this.osmUserAgent = osmUserAgent;
    }

    /** Sync satellite events and current events; each record is upserted by provider ID. */
    public Map<String, Object> syncLive() {
        Map<String, Object> counts = new LinkedHashMap<>();
        runSync(counts, "eonet", this::syncEonet);
        runSync(counts, "firms", this::syncFirms);
        return counts;
    }

    private void runSync(Map<String, Object> counts, String name, java.util.function.IntSupplier action) {
        try { counts.put(name, action.getAsInt()); }
        catch (Exception e) { counts.put(name + "Error", e.getMessage()); }
    }

    public int syncEonet() {
        JsonNode root = http.getForObject("https://eonet.gsfc.nasa.gov/api/v3/events?status=open&limit=200", JsonNode.class);
        int saved = 0;
        for (JsonNode event : root.path("events")) {
            saved += saveEonetEvent(event);
        }
        return saved;
    }

    private int saveEonetEvent(JsonNode event) {
        String id = event.path("id").asText();
        String category = event.path("categories").path(0).path("title").asText("natural-event");
        JsonNode geometries = event.path("geometry");
        JsonNode last = geometries.path(Math.max(0, geometries.size() - 1));
        JsonNode coordinates = last.path("coordinates");
        while (coordinates.isArray() && coordinates.size() > 0 && !coordinates.get(0).isNumber()) coordinates = coordinates.get(0);
        Double lon = coordinates.isArray() && coordinates.size() >= 2 ? coordinates.get(0).asDouble() : null;
        Double lat = coordinates.isArray() && coordinates.size() >= 2 ? coordinates.get(1).asDouble() : null;
        return upsert("nasa-eonet", id, "event", event.path("title").asText(), category,
                lon, lat, last.path("date").asText(null), event) ? 1 : 0;
    }

    public int syncEonetHistoryChunk(LocalDate start, LocalDate end) {
        String url = UriComponentsBuilder.fromUriString("https://eonet.gsfc.nasa.gov/api/v3/events")
                .queryParam("status", "all").queryParam("limit", 1000)
                .queryParam("start", start).queryParam("end", end)
                .queryParam("bbox", "68,6,98,37.5").build().encode().toUriString();
        JsonNode root = http.getForObject(url, JsonNode.class);
        int saved = 0;
        if (root != null) for (JsonNode event : root.path("events")) saved += saveEonetEvent(event);
        return saved;
    }

    public int syncFirms() {
        if (firmsKey.isBlank()) return 0;
        // India bounding box; keep requests small and within FIRMS' rate limits.
        String url = "https://firms.modaps.eosdis.nasa.gov/api/area/csv/" + firmsKey + "/" + firmsSensor + "/68,6,98,36/1";
        return syncFirmsCsv(url);
    }

    public int syncFirmsHistoryChunk(LocalDate start, LocalDate end) {
        if (firmsKey.isBlank()) return 0;
        int dayRange = (int) ChronoUnit.DAYS.between(start, end) + 1;
        String url = "https://firms.modaps.eosdis.nasa.gov/api/area/csv/" + firmsKey
                + "/VIIRS_SNPP_SP/68,6,98,36/" + dayRange + "/" + start;
        return syncFirmsCsv(url);
    }

    private int syncFirmsCsv(String url) {
        String csv = http.getForObject(url, String.class);
        if (csv == null || csv.isBlank()) return 0;
        String[] lines = csv.split("\\R");
        if (lines.length < 2) return 0;
        String[] headers = lines[0].split(",", -1);
        Map<String, Integer> ix = new HashMap<>();
        for (int i = 0; i < headers.length; i++) ix.put(headers[i].trim().toLowerCase(Locale.ROOT), i);
        int saved = 0;
        for (int n = 1; n < lines.length; n++) {
            String[] row = lines[n].split(",", -1);
            if (row.length < headers.length) continue;
            Map<String, String> fields = new LinkedHashMap<>();
            for (int i = 0; i < headers.length; i++) fields.put(headers[i].trim(), row[i]);
            Double lat = number(row, ix.get("latitude")), lon = number(row, ix.get("longitude"));
            String date = fields.getOrDefault("acq_date", "") + "T" + fields.getOrDefault("acq_time", "");
            String key = String.join("-", fields.getOrDefault("latitude", ""), fields.getOrDefault("longitude", ""), date,
                    fields.getOrDefault("satellite", ""), fields.getOrDefault("instrument", ""));
            saved += upsert("nasa-firms", key, "fire", "Satellite fire detection", "India", lon, lat, date, fields) ? 1 : 0;
        }
        return saved;
    }

    private Double number(String[] row, Integer index) {
        if (index == null || index >= row.length) return null;
        try { return Double.valueOf(row[index]); } catch (NumberFormatException ex) { return null; }
    }

    private boolean upsert(String source, String key, String type, String title, String area,
                           Double lon, Double lat, String at, Object payload) {
        ExternalRecord r = records.findBySourceAndExternalId(source, key).orElseGet(ExternalRecord::new);
        boolean fresh = r.id == null;
        r.source = source; r.externalId = key; r.recordType = type; r.title = title; r.area = area;
        r.longitude = lon; r.latitude = lat; r.observedAt = at;
        try { r.payloadJson = json.writeValueAsString(payload); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize external response", e); }
        r.fetchedAt = java.time.Instant.now(); records.save(r);
        return fresh;
    }

    /** NASA POWER daily history for one configured reference point (default Kolkata). */
    public int syncPower() {
        LocalDate end = LocalDate.now().minusDays(2);
        LocalDate start = end.minusDays(30);
        return syncPowerRange(start, end);
    }

    public int syncPowerHistory() {
        LocalDate end = LocalDate.now().minusDays(2);
        return syncPowerRange(end.minusYears(10), end);
    }

    private int syncPowerRange(LocalDate start, LocalDate end) {
        String url = UriComponentsBuilder.fromUriString("https://power.larc.nasa.gov/api/temporal/daily/point")
                .queryParam("parameters", "T2M,PRECTOTCORR,RH2M,WS10M")
                .queryParam("community", "SB").queryParam("longitude", powerLongitude)
                .queryParam("latitude", powerLatitude).queryParam("start", start.format(DateTimeFormatter.BASIC_ISO_DATE))
                .queryParam("end", end.format(DateTimeFormatter.BASIC_ISO_DATE)).queryParam("format", "JSON")
                .build().encode().toUriString();
        JsonNode root = http.getForObject(url, JsonNode.class);
        JsonNode properties = root == null ? null : root.path("properties").path("parameter");
        if (properties == null || properties.isMissingNode()) return 0;
        TreeSet<String> dates = new TreeSet<>(); properties.properties().forEach(e -> e.getValue().fieldNames().forEachRemaining(dates::add));
        int saved = 0;
        for (String date : dates) {
            Map<String, Object> day = new LinkedHashMap<>();
            properties.properties().forEach(e -> day.put(e.getKey(), e.getValue().path(date).asDouble(Double.NaN)));
            saved += upsert("nasa-power", powerLatitude + "," + powerLongitude + ":" + date,
                    "historical-weather", "NASA POWER daily weather", "configured reference point",
                    Double.valueOf(powerLongitude), Double.valueOf(powerLatitude), date, day) ? 1 : 0;
        }
        return saved;
    }

    public Map<String, Object> startTenYearBackfill() {
        LocalDate start = LocalDate.now().minusYears(10);
        LocalDate end = LocalDate.now().minusDays(2);
        for (String source : List.of("eonet-history", "firms-history", "power-history")) {
            SyncCheckpoint cp = checkpoints.findBySource(source).orElseGet(SyncCheckpoint::new);
            cp.source = source; cp.nextDate = start; cp.endDate = end; cp.updatedAt = java.time.Instant.now();
            checkpoints.save(cp);
        }
        return Map.of("started", true, "from", start.toString(), "through", end.toString(),
                "firms", firmsKey.isBlank() ? "waiting for FIRMS_MAP_KEY" : "queued");
    }

    /** Processes one bounded chunk at a time so the ten-year import can resume after restarts. */
    public Map<String, Object> processBackfillChunk() {
        for (String source : List.of("power-history", "eonet-history", "firms-history")) {
            SyncCheckpoint cp = checkpoints.findBySource(source).orElse(null);
            if (cp == null || cp.nextDate.isAfter(cp.endDate)) continue;
            LocalDate from = cp.nextDate, through;
            int saved;
            switch (source) {
                case "power-history" -> { through = cp.endDate; saved = syncPowerRange(from, through); }
                case "eonet-history" -> {
                    through = from.plusMonths(1).minusDays(1);
                    if (through.isAfter(cp.endDate)) through = cp.endDate;
                    saved = syncEonetHistoryChunk(from, through);
                }
                default -> {
                    if (firmsKey.isBlank()) return Map.of("source", source, "status", "waiting for FIRMS_MAP_KEY");
                    through = from.plusDays(4);
                    if (through.isAfter(cp.endDate)) through = cp.endDate;
                    saved = syncFirmsHistoryChunk(from, through);
                }
            }
            cp.nextDate = through.plusDays(1); cp.updatedAt = java.time.Instant.now(); checkpoints.save(cp);
            return Map.of("source", source, "from", from.toString(), "through", through.toString(), "new_records", saved,
                    "complete", cp.nextDate.isAfter(cp.endDate));
        }
        return Map.of("status", "no pending backfill chunks");
    }

    public synchronized JsonNode geocode(String address) {
        throttleNominatim();
        String url = UriComponentsBuilder.fromUriString("https://nominatim.openstreetmap.org/search")
                .queryParam("q", address).queryParam("format", "jsonv2").queryParam("limit", 1).build().encode().toUriString();
        JsonNode result = nominatimGet(url);
        if (result == null || result.isEmpty()) throw new IllegalArgumentException("Address not found");
        return result.get(0);
    }

    public synchronized JsonNode reverse(Double lat, Double lon) {
        throttleNominatim();
        String url = UriComponentsBuilder.fromUriString("https://nominatim.openstreetmap.org/reverse")
                .queryParam("lat", lat).queryParam("lon", lon).queryParam("format", "jsonv2").build().encode().toUriString();
        return nominatimGet(url);
    }

    private JsonNode nominatimGet(String url) {
        HttpHeaders headers = new HttpHeaders(); headers.set(HttpHeaders.USER_AGENT, osmUserAgent);
        return http.exchange(URI.create(url), HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getBody();
    }

    private void throttleNominatim() {
        long wait = 1100 - (System.currentTimeMillis() - lastGeocodeCall);
        if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        lastGeocodeCall = System.currentTimeMillis();
    }

    public JsonNode route(Double fromLat, Double fromLon, Double toLat, Double toLon) {
        String url = "https://router.project-osrm.org/route/v1/driving/" + fromLon + "," + fromLat + ";" + toLon + "," + toLat + "?overview=full&geometries=geojson&steps=true";
        JsonNode result = http.getForObject(url, JsonNode.class);
        if (result == null || !"Ok".equals(result.path("code").asText())) throw new IllegalArgumentException("No drivable route found");
        return result.path("routes").path(0);
    }

    public ExternalRecordRepo repository() { return records; }
}
