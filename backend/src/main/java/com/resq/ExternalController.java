package com.resq;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class ExternalController {
    private final Auth auth;
    private final OpenMeteoService weather;
    private final GeoService geo;
    private final NasaService nasa;
    private final SyncJobs jobs;
    private final DisasterEventRepo events;
    private final PowerDailyRepo power;
    private final IncidentRepo incidents;
    private final UserRepo users;
    private final ResourceRepo resources;
    private final Dto dto;
    private final ShelterRepo shelters;
    private final RoadHazardRepo roadHazards;

    public ExternalController(Auth auth, OpenMeteoService weather, GeoService geo, NasaService nasa, SyncJobs jobs,
                              DisasterEventRepo events, PowerDailyRepo power, IncidentRepo incidents, UserRepo users,
                              ResourceRepo resources, Dto dto, ShelterRepo shelters, RoadHazardRepo roadHazards) {
        this.auth = auth;
        this.weather = weather;
        this.geo = geo;
        this.nasa = nasa;
        this.jobs = jobs;
        this.events = events;
        this.power = power;
        this.incidents = incidents;
        this.users = users;
        this.resources = resources;
        this.dto = dto;
        this.shelters = shelters;
        this.roadHazards = roadHazards;
    }

    private static final String AUTH = "Authorization";

    private void validateCoordinates(double lat, double lon) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid latitude/longitude");
    }

    /** Aggregated shape consumed by the React map. */
    @GetMapping("/map")
    public Map<String, Object> map(@RequestHeader(value = AUTH, required = false) String h) {
        User current = auth.require(h);
        List<Incident> incidentRows = current.role.equals("user")
                ? incidents.findByReporterIdOrderByCreatedAtDesc(current.id)
                : incidents.findAllByOrderBySeverityScoreDesc();
        List<Map<String, Object>> incidentDtos = incidentRows.stream().map(dto::incident).toList();
        List<Map<String, Object>> ngoRows = users.findByRole("ngo").stream()
                .filter(n -> n.lat != null && n.lon != null).map(n -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", n.id); row.put("name", n.orgName != null ? n.orgName : n.name);
                    row.put("lat", n.lat); row.put("lon", n.lon);
                    row.put("location_name", n.locationName);
                    Map<String, Integer> stock = new LinkedHashMap<>();
                    resources.findByNgoId(n.id).forEach(r -> stock.put(r.name, r.available));
                    row.put("stock", stock);
                    return row;
                }).toList();
        Instant since = Instant.now().minus(Duration.ofDays(3650));
        List<DisasterEvent> allEvents = events.findByEventTimeAfterOrderByEventTimeDesc(since);
        List<Map<String, Object>> nasaEvents = allEvents.stream().filter(e -> !"FIRMS".equalsIgnoreCase(e.source))
                .limit(500).map(e -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", e.id); row.put("title", e.title); row.put("category", e.category);
                    row.put("lat", e.lat); row.put("lon", e.lon);
                    row.put("location_name", e.locationName);
                    row.put("date", e.eventTime == null ? null : e.eventTime.toString());
                    return row;
                }).toList();
        List<List<Double>> fires = allEvents.stream().filter(e -> "FIRMS".equalsIgnoreCase(e.source)
                && e.lat != null && e.lon != null).limit(3000)
                .map(e -> List.of(e.lat, e.lon)).toList();
        return Map.of("incidents", incidentDtos, "ngos", ngoRows, "events", nasaEvents, "fires", fires);
    }

    /** Nominatim compatibility route used by the frontend. */
    @GetMapping("/geocode")
    public Map<String, Object> frontendGeocode(@RequestHeader(value = AUTH, required = false) String h,
                                       @RequestParam String q) {
        auth.require(h);
        return geo.geocode(q);
    }

    @GetMapping("/reverse")
    public Map<String, Object> frontendReverse(@RequestHeader(value = AUTH, required = false) String h,
                                       @RequestParam double lat, @RequestParam double lon) {
        auth.require(h);
        return geo.reverse(lat, lon);
    }

    /** Fastest and hazard-avoiding routes with coordinates converted to Leaflet's [lat, lon] format. */
    @GetMapping("/route")
    public Map<String, Object> frontendRoute(@RequestHeader(value = AUTH, required = false) String h,
                                     @RequestParam("from_lat") double fromLat, @RequestParam("from_lon") double fromLon,
                                     @RequestParam("to_lat") double toLat, @RequestParam("to_lon") double toLon,
                                     @RequestParam(defaultValue = "driving") String profile) {
        auth.require(h);
        validateCoordinates(fromLat, fromLon);
        validateCoordinates(toLat, toLon);
        Map<String, Map<String, Object>> options = geo.routeOptions(fromLat, fromLon, toLat, toLon,
                roadHazards.findByActiveTrue(), profile);
        Map<String, Object> result = new LinkedHashMap<>();
        options.forEach((name, route) -> result.put(name, clientRoute(route)));
        return result;
    }

    private Map<String, Object> clientRoute(Map<String, Object> raw) {
        Object geometry = raw.get("geometry");
        List<List<Double>> coordinates = new ArrayList<>();
        if (geometry instanceof Map<?, ?> g && g.get("coordinates") instanceof List<?> points) {
            for (Object point : points) if (point instanceof List<?> xy && xy.size() >= 2)
                coordinates.add(List.of(((Number) xy.get(1)).doubleValue(), ((Number) xy.get(0)).doubleValue()));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("coordinates", coordinates); result.put("distance_km", raw.get("distance_km"));
        result.put("duration_min", raw.get("duration_min"));
        result.put("reported_hazards", raw.get("reported_hazards"));
        result.put("route_verified", raw.get("route_verified"));
        result.put("safety_note", raw.get("safety_note"));
        result.put("routing_source", raw.get("routing_source"));
        result.put("routing_algorithm", raw.get("routing_algorithm"));
        result.put("routing_profile", raw.get("routing_profile"));
        result.put("candidate_route_count", raw.get("candidate_route_count"));
        return result;
    }

    @GetMapping("/shelters")
    public List<Map<String, Object>> listShelters(@RequestHeader(value = AUTH, required = false) String h,
                                                  @RequestParam double lat, @RequestParam double lon,
                                                  @RequestParam(defaultValue = "25") double km) {
        auth.require(h);
        double max = Math.max(1, Math.min(km, 100));
        validateCoordinates(lat, lon);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Shelter s : shelters.findAll()) {
            if (s.occupancy >= s.capacity) continue;
            double d = Allocator.haversine(lat, lon, s.lat, s.lon);
            if (d > max) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.id);
            row.put("name", s.name);
            row.put("type", s.facilityType);
            row.put("lat", s.lat);
            row.put("lon", s.lon);
            row.put("capacity", s.capacity);
            row.put("occupancy", s.occupancy);
            row.put("available_capacity", Math.max(0, s.capacity - s.occupancy));
            row.put("facilities", s.facilities);
            row.put("accessibility", s.accessibility);
            row.put("distance_km", Math.round(d * 10) / 10.0);
            row.put("source", s.source);
            row.put("verified_at", s.verifiedAt.toString());
            out.add(row);
        }
        out.sort(Comparator.comparingDouble(m -> ((Number) m.get("distance_km")).doubleValue()));
        return out;
    }

    @GetMapping("/road-hazards")
    public List<Map<String, Object>> listRoadHazards(@RequestHeader(value = AUTH, required = false) String h) {
        auth.require(h);
        List<Map<String, Object>> out = new ArrayList<>();
        for (RoadHazard rh : roadHazards.findByActiveTrue()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rh.id);
            row.put("hazard_type", rh.hazardType);
            row.put("description", rh.description);
            row.put("lat", rh.lat);
            row.put("lon", rh.lon);
            row.put("location_name", rh.locationName);
            row.put("radius_km", rh.radiusKm);
            row.put("source", rh.source);
            row.put("updated_at", rh.updatedAt.toString());
            out.add(row);
        }
        return out;
    }

    /** NASA POWER daily history rolled up for the climate chart; results are persisted by syncPower. */
    @GetMapping("/climate")
    public Map<String, Object> climate(@RequestHeader(value = AUTH, required = false) String h,
                                       @RequestParam double lat, @RequestParam double lon,
                                       @RequestParam(defaultValue = "365") int days) {
        auth.require(h);
        validateCoordinates(lat, lon);
        int count = Math.max(1, Math.min(days, 3650));
        double la = Math.round(lat * 100) / 100.0, lo = Math.round(lon * 100) / 100.0;
        LocalDate to = LocalDate.now().minusDays(3), from = to.minusDays(count);
        try { nasa.syncPower(la, lo, from, to); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "NASA POWER history is unavailable: " + e.getMessage()); }
        List<PowerDaily> rows = power.findByLatAndLonAndObsDateGreaterThanEqualOrderByObsDate(la, lo, from);
        TreeMap<YearMonth, Double> byMonth = new TreeMap<>();
        double total = 0;
        for (PowerDaily row : rows) if (row.rainMm != null) {
            total += row.rainMm;
            byMonth.merge(YearMonth.from(row.obsDate), row.rainMm, Double::sum);
        }
        List<Map<String, Object>> monthly = byMonth.entrySet().stream().map(e -> Map.<String, Object>of(
                "month", e.getKey().toString(), "rain_mm", Math.round(e.getValue() * 10) / 10.0)).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("lat", la); result.put("lon", lo); result.put("total_rain_mm", Math.round(total * 10) / 10.0);
        result.put("days", rows.size()); result.put("monthly", monthly);
        return result;
    }

    /** Five-day rainfall outlook; this is not an official weather warning. */
    @GetMapping("/weather/outlook")
    public List<Map<String, Object>> weatherOutlook(@RequestHeader(value = AUTH, required = false) String h,
                                                    @RequestParam(required = false) String q,
                                                    @RequestParam(required = false) Double lat,
                                                    @RequestParam(required = false) Double lon) {
        auth.require(h);
        return weather.rainfallOutlook(q, lat, lon);
    }

    @GetMapping("/weather")
    public Map<String, Object> weather(@RequestHeader(value = AUTH, required = false) String h,
                                       @RequestParam(defaultValue = "Kolkata") String city,
                                       @RequestParam(required = false) Double lat,
                                       @RequestParam(required = false) Double lon) {
        auth.require(h);
        return weather.weatherSummary(city, lat, lon);
    }

    @GetMapping("/geo/geocode")
    public Map<String, Object> geocode(@RequestHeader(value = AUTH, required = false) String h, @RequestParam String q) {
        auth.require(h);
        return geo.geocode(q);
    }

    @GetMapping("/geo/reverse")
    public Map<String, Object> reverse(@RequestHeader(value = AUTH, required = false) String h,
                                       @RequestParam double lat, @RequestParam double lon) {
        auth.require(h);
        return geo.reverse(lat, lon);
    }

    @GetMapping("/geo/route")
    public Map<String, Object> route(@RequestHeader(value = AUTH, required = false) String h,
                                     @RequestParam("from_lat") double fromLat, @RequestParam("from_lon") double fromLon,
                                     @RequestParam("to_lat") double toLat, @RequestParam("to_lon") double toLon,
                                     @RequestParam(defaultValue = "driving") String profile) {
        auth.require(h);
        validateCoordinates(fromLat, fromLon);
        validateCoordinates(toLat, toLon);
        Map<String, Object> result = new LinkedHashMap<>();
        geo.routeOptions(fromLat, fromLon, toLat, toLon, roadHazards.findByActiveTrue(), profile)
                .forEach(result::put);
        return result;
    }

    @GetMapping("/geo/route-nearest")
    public Map<String, Object> routeNearest(@RequestHeader(value = AUTH, required = false) String h,
                                            @RequestParam("incident_id") Long incidentId) {
        User current = auth.require(h, "admin", "ngo");
        Incident inc = incidents.findById(incidentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found"));
        User ngo = current.role.equals("ngo") ? current : users.findByRole("ngo").stream()
                .filter(n -> n.lat != null && n.lon != null)
                .min(Comparator.comparingDouble(n -> Allocator.haversine(inc.lat, inc.lon, n.lat, n.lon)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No NGO has a location"));
        if (ngo.lat == null || ngo.lon == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Your NGO profile has no saved location");
        Map<String, Map<String, Object>> options = geo.routeOptions(ngo.lat, ngo.lon, inc.lat, inc.lon,
                roadHazards.findByActiveTrue());
        Map<String, Object> out = new LinkedHashMap<>(options.get("fastest"));
        out.put("fastest", options.get("fastest"));
        out.put("safer", options.get("safer"));
        out.put("ngo", ngo.orgName != null ? ngo.orgName : ngo.name);
        out.put("ngo_lat", ngo.lat);
        out.put("ngo_lon", ngo.lon);
        return out;
    }

    @GetMapping("/events")
    public List<Map<String, Object>> events(@RequestHeader(value = AUTH, required = false) String h,
                                            @RequestParam(defaultValue = "30") int days,
                                            @RequestParam(required = false) String source) {
        auth.require(h);
        Instant from = Instant.now().minus(Duration.ofDays(Math.max(1, Math.min(days, 3650))));
        List<DisasterEvent> rows = source == null || source.isBlank()
                ? events.findByEventTimeAfterOrderByEventTimeDesc(from)
                : events.findBySourceAndEventTimeAfterOrderByEventTimeDesc(source.toUpperCase(), from);
        return rows.stream().limit(3000).map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.id);
            m.put("source", e.source);
            m.put("title", e.title);
            m.put("category", e.category);
            m.put("type", NasaService.ourType(e.category));
            m.put("lat", e.lat);
            m.put("lon", e.lon);
            m.put("event_time", e.eventTime == null ? null : e.eventTime.toString());
            m.put("status", e.status);
            m.put("magnitude", e.magnitude);
            m.put("url", e.url);
            return m;
        }).collect(Collectors.toList());
    }

    @GetMapping("/ngos")
    public List<Map<String, Object>> ngos(@RequestHeader(value = AUTH, required = false) String h) {
        auth.require(h);
        return users.findByRole("ngo").stream().filter(n -> n.lat != null && n.lon != null).map(n -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.id);
            m.put("name", n.orgName != null ? n.orgName : n.name);
            m.put("lat", n.lat);
            m.put("lon", n.lon);
            return m;
        }).collect(Collectors.toList());
    }

    @GetMapping("/history/power")
    public Map<String, Object> history(@RequestHeader(value = AUTH, required = false) String h,
                                       @RequestParam double lat, @RequestParam double lon,
                                       @RequestParam(defaultValue = "365") int days) throws Exception {
        auth.require(h);
        double la = Math.round(lat * 100) / 100.0, lo = Math.round(lon * 100) / 100.0;
        int d = Math.max(1, Math.min(days, 3650));
        LocalDate to = LocalDate.now().minusDays(3), from = to.minusDays(d);
        if (power.countByLatAndLon(la, lo) < d / 2) nasa.syncPower(la, lo, from, to);          // fetch + save on first use
        List<PowerDaily> rows = power.findByLatAndLonAndObsDateGreaterThanEqualOrderByObsDate(la, lo, from);
        List<Map<String, Object>> list = new ArrayList<>();
        double rain = 0, maxDay = 0;
        for (PowerDaily r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", r.obsDate.toString());
            m.put("rain_mm", r.rainMm);
            m.put("temp_c", r.tempC);
            m.put("humidity", r.humidity);
            m.put("wind_ms", r.windMs);
            list.add(m);
            if (r.rainMm != null) { rain += r.rainMm; maxDay = Math.max(maxDay, r.rainMm); }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("lat", la);
        out.put("lon", lo);
        out.put("total_rain_mm", Math.round(rain * 10) / 10.0);
        out.put("max_daily_rain_mm", maxDay);
        out.put("days", list);
        return out;
    }

    @PostMapping("/admin/sync")
    public Map<String, Object> sync(@RequestHeader(value = AUTH, required = false) String h,
                                    @RequestParam(defaultValue = "live") String mode) {
        auth.require(h, "admin");
        return mode.equals("history") ? jobs.syncHistory(365) : jobs.syncLive();
    }
}
