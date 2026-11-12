package com.resq;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Nominatim (address <-> coordinates) and OSRM (road route). Free public servers: keep usage light. */
@Service
public class GeoService {
    private final ApiClient http;
    private final ObjectMapper om = new ObjectMapper();
    private final String userAgent;
    private final String osrmBase;
    private final String footBase;
    private final Map<String, Map<String, Object>> cache = new ConcurrentHashMap<>();
    private long lastCall = 0;

    public GeoService(ApiClient http,
                      @Value("${nominatim.user-agent}") String userAgent,
                      @Value("${osrm.base-url}") String osrmBase,
                      @Value("${osrm.foot-base-url:https://routing.openstreetmap.de/routed-foot}") String footBase) {
        this.http = http;
        this.userAgent = userAgent;
        this.osrmBase = osrmBase;
        this.footBase = footBase;
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    /** Nominatim allows max 1 request/second and requires a real User-Agent. */
    private synchronized String nominatim(String url) {
        long wait = 1100 - (System.currentTimeMillis() - lastCall);
        if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException ignored) { }
        lastCall = System.currentTimeMillis();
        return http.get(url, Map.of("User-Agent", userAgent, "Accept-Language", "en"));
    }

    private JsonNode parse(String body) {
        try { return om.readTree(body); } catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Bad JSON from map service"); }
    }

    /** "Salt Lake, Kolkata" -> {lat, lon, display_name} */
    public Map<String, Object> geocode(String query) {
        String key = "g:" + query.trim().toLowerCase();
        if (cache.containsKey(key)) return cache.get(key);
        JsonNode arr = parse(nominatim("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&countrycodes=in&q=" + enc(query)));
        if (!arr.isArray() || arr.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Address not found");
        JsonNode r = arr.get(0);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("lat", r.path("lat").asDouble());
        out.put("lon", r.path("lon").asDouble());
        out.put("display_name", r.path("display_name").asText());
        cache.put(key, out);
        return out;
    }

    /** (lat, lon) -> address text */
    public Map<String, Object> reverse(double lat, double lon) {
        String key = "r:" + Math.round(lat * 10000) + "," + Math.round(lon * 10000);
        if (cache.containsKey(key)) return cache.get(key);
        JsonNode r = parse(nominatim("https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=" + lat + "&lon=" + lon));
        if (r.has("error")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No address at this location");
        JsonNode a = r.path("address");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("display_name", r.path("display_name").asText());
        out.put("city", a.path("city").asText(a.path("town").asText(a.path("village").asText(a.path("county").asText("")))));
        out.put("state", a.path("state").asText(""));
        out.put("postcode", a.path("postcode").asText(""));
        cache.put(key, out);
        return out;
    }

    /** Road route using OpenStreetMap routing services. Geometry coordinates are [lon, lat]. */
    public Map<String, Object> route(double fromLat, double fromLon, double toLat, double toLon,
                                     List<RoadHazard> hazards) {
        return routeOptions(fromLat, fromLon, toLat, toLon, hazards).get("fastest");
    }

    /** Fastest OSRM route plus a Dijkstra-selected route that penalizes reported hazards. */
    public Map<String, Map<String, Object>> routeOptions(double fromLat, double fromLon,
                                                          double toLat, double toLon,
                                                          List<RoadHazard> hazards) {
        return routeOptions(fromLat, fromLon, toLat, toLon, hazards, "driving");
    }

    public Map<String, Map<String, Object>> routeOptions(double fromLat, double fromLon,
                                                          double toLat, double toLon,
                                                          List<RoadHazard> hazards, String profile) {
        if (!"driving".equals(profile) && !"walking".equals(profile))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Routing profile must be driving or walking");
        String base = "walking".equals(profile) ? footBase : osrmBase;
        String url = base + "/route/v1/driving/" + fromLon + "," + fromLat + ";" + toLon + "," + toLat
                + "?overview=full&geometries=geojson&alternatives=true";
        JsonNode r = parse(http.get(url, Map.of("User-Agent", userAgent)));
        if (!"Ok".equals(r.path("code").asText()) || !r.path("routes").isArray() || r.path("routes").isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No road route found");
        List<JsonNode> routes = new ArrayList<>();
        r.path("routes").forEach(routes::add);
        JsonNode fastest = routes.stream().min(Comparator.comparingDouble(x -> x.path("duration").asDouble())).orElseThrow();
        List<RoadHazard> activeHazards = hazards.stream().filter(h -> h.active).toList();
        Map<String, Object> fastestOption = routeSummary(fastest.path("geometry").path("coordinates"),
                fastest.path("distance").asDouble() / 1000, fastest.path("duration").asDouble(),
                activeHazards, "Fastest returned OpenStreetMap route", profile);
        Map<String, Object> saferOption = dijkstraRoute(routes, activeHazards, profile);
        fastestOption.put("candidate_route_count", routes.size());
        saferOption.put("candidate_route_count", routes.size());
        Map<String, Map<String, Object>> options = new LinkedHashMap<>();
        options.put("fastest", fastestOption);
        options.put("safer", saferOption);
        return options;
    }

    public Map<String, Object> route(double fromLat, double fromLon, double toLat, double toLon) {
        return route(fromLat, fromLon, toLat, toLon, List.of());
    }

    private Map<String, Object> dijkstraRoute(List<JsonNode> routes, List<RoadHazard> hazards, String profile) {
        Map<String, List<RouteEdge>> graph = new HashMap<>();
        String start = null, destination = null;
        for (JsonNode route : routes) {
            JsonNode coordinates = route.path("geometry").path("coordinates");
            if (!coordinates.isArray() || coordinates.size() < 2) continue;
            double duration = route.path("duration").asDouble();
            List<Coordinate> points = new ArrayList<>();
            double routeDistance = 0;
            for (JsonNode point : coordinates) {
                if (!point.isArray() || point.size() < 2) continue;
                Coordinate coordinate = new Coordinate(point.get(0).asDouble(), point.get(1).asDouble());
                if (!points.isEmpty()) routeDistance += distanceKm(points.get(points.size() - 1), coordinate);
                points.add(coordinate);
            }
            if (points.size() < 2 || routeDistance == 0) continue;
            String routeStart = key(points.get(0));
            String routeEnd = key(points.get(points.size() - 1));
            if (start == null) {
                start = routeStart;
                destination = routeEnd;
            }
            for (int i = 1; i < points.size(); i++) {
                Coordinate a = points.get(i - 1), b = points.get(i);
                double segmentKm = distanceKm(a, b);
                List<RoadHazard> segmentHazards = hazards.stream()
                        .filter(h -> pointSegmentDistanceKm(h.lat, h.lon, a, b) <= h.radiusKm)
                        .toList();
                double segmentSeconds = duration * segmentKm / routeDistance;
                RouteEdge edge = new RouteEdge(key(b), segmentKm, segmentSeconds, segmentHazards);
                graph.computeIfAbsent(key(a), unused -> new ArrayList<>()).add(edge);
            }
        }
        if (start == null || destination == null)
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Routing service returned invalid route geometry");

        Map<String, Double> cost = new HashMap<>();
        Map<String, RouteStep> previous = new HashMap<>();
        PriorityQueue<RouteVisit> queue = new PriorityQueue<>(Comparator.comparingDouble(RouteVisit::cost));
        cost.put(start, 0.0);
        queue.add(new RouteVisit(start, 0));
        while (!queue.isEmpty()) {
            RouteVisit current = queue.remove();
            if (current.cost > cost.getOrDefault(current.node, Double.POSITIVE_INFINITY)) continue;
            if (current.node.equals(destination)) break;
            for (RouteEdge edge : graph.getOrDefault(current.node, List.of())) {
                double riskPenalty = edge.hazards.isEmpty() ? 0 : edge.distanceKm * 3600 * edge.hazards.size();
                double nextCost = current.cost + edge.durationSeconds + riskPenalty;
                if (nextCost < cost.getOrDefault(edge.to, Double.POSITIVE_INFINITY)) {
                    cost.put(edge.to, nextCost);
                    previous.put(edge.to, new RouteStep(current.node, edge));
                    queue.add(new RouteVisit(edge.to, nextCost));
                }
            }
        }
        if (!cost.containsKey(destination))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No alternate road path is available");

        List<RouteEdge> path = new ArrayList<>();
        for (String node = destination; !node.equals(start); ) {
            RouteStep step = previous.get(node);
            if (step == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reconstruct the safer route");
            path.add(step.edge);
            node = step.from;
        }
        Collections.reverse(path);
        List<Coordinate> coordinates = new ArrayList<>();
        String node = start;
        for (RouteEdge edge : path) {
            if (coordinates.isEmpty()) coordinates.add(parseKey(node));
            coordinates.add(parseKey(edge.to));
            node = edge.to;
        }
        double distanceKm = path.stream().mapToDouble(RouteEdge::distanceKm).sum();
        double durationSeconds = path.stream().mapToDouble(RouteEdge::durationSeconds).sum();
        return routeSummary(coordinates, distanceKm, durationSeconds, hazards,
                "Dijkstra over OpenStreetMap route alternatives", profile);
    }

    private Map<String, Object> routeSummary(JsonNode sourceCoordinates, double distanceKm, double durationSeconds,
                                             List<RoadHazard> hazards, String algorithm, String profile) {
        List<Coordinate> coordinates = new ArrayList<>();
        for (JsonNode point : sourceCoordinates) {
            if (point.isArray() && point.size() >= 2)
                coordinates.add(new Coordinate(point.get(0).asDouble(), point.get(1).asDouble()));
        }
        return routeSummary(coordinates, distanceKm, durationSeconds, hazards, algorithm, profile);
    }

    private Map<String, Object> routeSummary(List<Coordinate> coordinates, double distanceKm, double durationSeconds,
                                             List<RoadHazard> hazards, String algorithm, String profile) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("distance_km", Math.round(distanceKm * 10) / 10.0);
        out.put("duration_min", Math.round(durationSeconds / 6.0) / 10.0);
        Map<String, Object> geometry = new LinkedHashMap<>();
        geometry.put("type", "LineString");
        geometry.put("coordinates", coordinates.stream().map(c -> List.of(c.lon, c.lat)).toList());
        out.put("geometry", geometry);
        out.put("routing_source", "OpenStreetMap routing service");
        out.put("routing_algorithm", algorithm);
        out.put("routing_profile", profile);
        out.put("routing_updated_at", java.time.Instant.now().toString());
        applyHazardNotes(out, coordinates, hazards);
        return out;
    }

    private void applyHazardNotes(Map<String, Object> out, List<Coordinate> coordinates, List<RoadHazard> hazards) {
        List<Map<String, Object>> affected = new ArrayList<>();
        for (RoadHazard hazard : hazards) {
            double nearest = Double.POSITIVE_INFINITY;
            for (int i = 1; i < coordinates.size(); i++)
                nearest = Math.min(nearest, pointSegmentDistanceKm(hazard.lat, hazard.lon,
                        coordinates.get(i - 1), coordinates.get(i)));
            if (nearest <= hazard.radiusKm) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("type", hazard.hazardType);
                row.put("description", hazard.description);
                row.put("source", hazard.source);
                row.put("updated_at", hazard.updatedAt.toString());
                row.put("distance_km", Math.round(nearest * 100) / 100.0);
                affected.add(row);
            }
        }
        out.put("reported_hazards", affected);
        out.put("route_verified", affected.isEmpty());
        out.put("safety_note", affected.isEmpty()
                ? "No reported road hazards intersect this route. This is not a real-time safety guarantee."
                : "This route intersects reported hazards. Check local conditions before travel.");
    }

    private static String key(Coordinate coordinate) {
        return Math.round(coordinate.lon * 1_000_000) + "," + Math.round(coordinate.lat * 1_000_000);
    }

    private static Coordinate parseKey(String key) {
        String[] parts = key.split(",", 2);
        return new Coordinate(Long.parseLong(parts[0]) / 1_000_000.0, Long.parseLong(parts[1]) / 1_000_000.0);
    }

    private static double distanceKm(Coordinate a, Coordinate b) {
        return Allocator.haversine(a.lat, a.lon, b.lat, b.lon);
    }

    private static double pointSegmentDistanceKm(double lat, double lon, Coordinate a, Coordinate b) {
        double scale = Math.max(1e-6, Math.abs(Math.cos(Math.toRadians((a.lat + b.lat + lat) / 3))));
        double ax = a.lon * scale, ay = a.lat, bx = b.lon * scale, by = b.lat;
        double px = lon * scale, py = lat;
        double dx = bx - ax, dy = by - ay;
        double lengthSquared = dx * dx + dy * dy;
        double t = lengthSquared == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / lengthSquared));
        double nearestLat = ay + t * dy;
        double nearestLon = (ax + t * dx) / scale;
        return Allocator.haversine(lat, lon, nearestLat, nearestLon);
    }

    private record Coordinate(double lon, double lat) {}
    private record RouteEdge(String to, double distanceKm, double durationSeconds, List<RoadHazard> hazards) {}
    private record RouteStep(String from, RouteEdge edge) {}
    private record RouteVisit(String node, double cost) {}
}