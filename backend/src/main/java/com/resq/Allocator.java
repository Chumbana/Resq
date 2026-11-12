package com.resq;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resource allocation: prefers Python OR-Tools plan when available; applies inventory transactionally in Java. */
@Service
public class Allocator {
    private final UserRepo users;
    private final ResourceRepo resources;
    private final TaskRepo tasks;
    private final IncidentRepo incidents;
    private final MlClient ml;

    public Allocator(UserRepo users, ResourceRepo resources, TaskRepo tasks, IncidentRepo incidents, MlClient ml) {
        this.users = users;
        this.resources = resources;
        this.tasks = tasks;
        this.incidents = incidents;
        this.ml = ml;
    }

    public record Result(List<Task> tasks, Map<String, Integer> shortfall, Map<String, Object> explanation) {}

    public static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLon / 2), 2);
        return 6371 * 2 * Math.asin(Math.sqrt(a));
    }

    @Transactional
    public Result allocate(Incident inc, String adminOverrideReason) {
        Map<String, Integer> remaining = new LinkedHashMap<>(Dto.parse(inc.needsJson));
        List<User> ngos = new ArrayList<>();
        for (User u : users.findByRole("ngo")) if (u.lat != null && u.lon != null) ngos.add(u);

        Map<String, Object> mlPayload = buildMlPayload(inc, ngos, remaining);
        Map<String, Object> mlPlan = ml.allocate(mlPayload);
        Map<String, Object> explanation = extractExplanation(mlPlan, inc, adminOverrideReason);

        List<Task> created = new ArrayList<>();
        if (mlPlan != null && !Boolean.TRUE.equals(mlPlan.get("fallback")) && mlPlan.get("assignments") instanceof List<?> assigns) {
            for (Object row : assigns) {
                if (!(row instanceof Map<?, ?> m)) continue;
                Number ngoId = (Number) m.get("ngo_id");
                if (ngoId == null) continue;
                User ngo = users.findById(ngoId.longValue()).orElse(null);
                if (ngo == null) continue;
                @SuppressWarnings("unchecked")
                Map<String, Integer> plan = normalizePlan((Map<String, Object>) m.get("plan"));
                if (plan.isEmpty()) continue;
                if (!reserveStock(ngo.id, plan, remaining)) continue;
                Task t = saveTask(inc, ngo, plan, m);
                created.add(t);
            }
        }

        if (created.isEmpty()) created.addAll(greedyAllocate(inc, ngos, remaining, explanation));

        inc.status = created.isEmpty() ? "open" : "assigned";
        incidents.save(inc);

        Map<String, Integer> shortfall = new LinkedHashMap<>();
        remaining.forEach((k, v) -> { if (v > 0) shortfall.put(k, v); });
        if (!shortfall.isEmpty()) explanation.put("remaining_shortages", shortfall);
        return new Result(created, shortfall, explanation);
    }

    private List<Task> greedyAllocate(Incident inc, List<User> ngos, Map<String, Integer> remaining,
                                      Map<String, Object> explanation) {
        ngos.sort(Comparator.comparingDouble((User n) -> haversine(inc.lat, inc.lon, n.lat, n.lon)));
        List<Task> created = new ArrayList<>();
        explanation.putIfAbsent("method", "greedy_nearest_ngo_fallback");
        for (User ngo : ngos) {
            if (created.size() == 3 || remaining.values().stream().noneMatch(v -> v > 0)) break;
            Map<String, Resource> stock = new HashMap<>();
            for (Resource r : resources.findByNgoId(ngo.id)) stock.put(r.name, r);
            Map<String, Integer> plan = new LinkedHashMap<>();
            for (Map.Entry<String, Integer> need : remaining.entrySet()) {
                Resource r = stock.get(need.getKey());
                if (need.getValue() > 0 && r != null && r.available > 0)
                    plan.put(need.getKey(), Math.min(need.getValue(), r.available));
            }
            if (plan.isEmpty()) continue;
            if (!reserveStock(ngo.id, plan, remaining)) continue;
            created.add(saveTask(inc, ngo, plan, Map.of(
                    "why_ngo", "Nearest NGO with available stock (fallback allocator)",
                    "distance_km", haversine(inc.lat, inc.lon, ngo.lat, ngo.lon))));
        }
        return created;
    }

    private boolean reserveStock(Long ngoId, Map<String, Integer> plan, Map<String, Integer> remaining) {
        Map<String, Resource> stock = new HashMap<>();
        for (Resource r : resources.findByNgoId(ngoId)) stock.put(r.name, r);
        for (Map.Entry<String, Integer> p : plan.entrySet()) {
            Resource r = stock.get(p.getKey());
            if (r == null || r.available < p.getValue()) return false;
        }
        for (Map.Entry<String, Integer> p : plan.entrySet()) {
            Resource r = stock.get(p.getKey());
            r.available -= p.getValue();
            r.allocated += p.getValue();
            resources.save(r);
            remaining.merge(p.getKey(), -p.getValue(), Integer::sum);
        }
        return true;
    }

    private Task saveTask(Incident inc, User ngo, Map<String, Integer> plan, Map<?, ?> meta) {
        double dist = haversine(inc.lat, inc.lon, ngo.lat, ngo.lon);
        Task t = new Task();
        t.incidentId = inc.id;
        t.ngoId = ngo.id;
        t.planJson = Dto.json(plan);
        t.distanceKm = Math.round(dist * 10) / 10.0;
        t.etaHours = Math.round((dist / 40 * (inc.roadBlocked ? 1.5 : 1.0) + 0.25) * 10) / 10.0;
        Map<String, Object> ex = new LinkedHashMap<>();
        ex.put("ngo", ngo.orgName != null ? ngo.orgName : ngo.name);
        ex.put("distance_km", t.distanceKm);
        ex.put("eta_hours", t.etaHours);
        if (meta.get("why_ngo") != null) ex.put("why_ngo", meta.get("why_ngo"));
        if (meta.get("priority_reason") != null) ex.put("priority_reason", meta.get("priority_reason"));
        t.explanationJson = Dto.json(ex);
        return tasks.save(t);
    }

    private Map<String, Object> buildMlPayload(Incident inc, List<User> ngos, Map<String, Integer> needs) {
        List<Map<String, Object>> ngoRows = new ArrayList<>();
        for (User n : ngos) {
            Map<String, Integer> stock = new LinkedHashMap<>();
            resources.findByNgoId(n.id).forEach(r -> stock.put(r.name, r.available));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", n.id);
            row.put("lat", n.lat);
            row.put("lon", n.lon);
            row.put("stock", stock);
            ngoRows.add(row);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("incident_id", inc.id);
        payload.put("severity_score", inc.severityScore);
        payload.put("people_affected", inc.peopleAffected);
        payload.put("lat", inc.lat);
        payload.put("lon", inc.lon);
        payload.put("road_blocked", inc.roadBlocked);
        payload.put("needs", needs);
        payload.put("ngos", ngoRows);
        payload.put("max_ngos", 3);
        payload.put("fairness_min_distance_km", 15);
        return payload;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractExplanation(Map<String, Object> mlPlan, Incident inc, String override) {
        Map<String, Object> explanation = new LinkedHashMap<>();
        if (mlPlan == null) return explanation;
        if (mlPlan.get("explanation") instanceof Map<?, ?> ex) explanation.putAll((Map<String, Object>) ex);
        explanation.put("incident_priority", Map.of(
                "severity", inc.severity,
                "score", inc.severityScore,
                "people_affected", inc.peopleAffected));
        if (override != null && !override.isBlank()) explanation.put("admin_override_reason", override);
        return explanation;
    }

    private static Map<String, Integer> normalizePlan(Map<String, Object> raw) {
        Map<String, Integer> plan = new LinkedHashMap<>();
        if (raw == null) return plan;
        raw.forEach((k, v) -> {
            if (v instanceof Number n) plan.put(k, n.intValue());
        });
        return plan;
    }

    @Transactional
    public void release(Task t) {
        Dto.parse(t.planJson).forEach((name, qty) -> resources.findByNgoIdAndName(t.ngoId, name).ifPresent(r -> {
            r.available += qty;
            r.allocated = Math.max(0, r.allocated - qty);
            resources.save(r);
        }));
    }
}
