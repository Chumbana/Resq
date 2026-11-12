package com.resq;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;

/** Tasks, resources, read-only stored alerts, dashboard numbers, insights and weather. */
@RestController
@RequestMapping("/api")
public class OpsController {
    private static final List<String> ACTIVE =
        List.of("open", "assigned", "in_progress");

    private static final Map<String, List<String>> FLOW = Map.of(
        "assigned", List.of("accepted", "declined"),
        "accepted", List.of("en_route"),
        "en_route", List.of("completed")
    );

    private final Auth auth;
    private final Dto dto;
    private final UserRepo users;
    private final IncidentRepo incidents;
    private final TaskRepo tasks;
    private final ResourceRepo resources;
    private final AlertRepo alerts;
    private final HistoricalRepo history;
    private final Allocator allocator;
    private final MlClient ml;
    private final LiveUpdateService live;

    public OpsController(
            Auth auth,
            Dto dto,
            UserRepo users,
            IncidentRepo incidents,
            TaskRepo tasks,
            ResourceRepo resources,
            AlertRepo alerts,
            HistoricalRepo history,
            Allocator allocator,
            MlClient ml,
            LiveUpdateService live) {
        this.auth = auth;
        this.dto = dto;
        this.users = users;
        this.incidents = incidents;
        this.tasks = tasks;
        this.resources = resources;
        this.alerts = alerts;
        this.history = history;
        this.allocator = allocator;
        this.ml = ml;
        this.live = live;
    }

    // ---------- tasks (NGO work) ----------

    @GetMapping("/tasks")
    public List<Map<String, Object>> listTasks(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User user = auth.require(header, "ngo", "admin");

        List<Task> rows = user.role.equals("ngo")
            ? tasks.findByNgoIdOrderByCreatedAtDesc(user.id)
            : tasks.findAllByOrderByCreatedAtDesc();

        return rows.stream()
            .map(dto::task)
            .collect(Collectors.toList());
    }

    @PostMapping("/tasks/{id}/status")
    public Map<String, Object> updateTask(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id,
            @Valid @RequestBody Requests.StatusIn input) {
        User user = auth.require(header, "ngo");

        Task task = tasks.findById(id).orElse(null);
        if (task == null || !task.ngoId.equals(user.id)) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Task not found"
            );
        }

        if (!FLOW.getOrDefault(task.status, List.of()).contains(input.status())) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Cannot move from " + task.status + " to " + input.status()
            );
        }

        task.status = input.status();
        tasks.save(task);

        Incident incident = incidents.findById(task.incidentId).orElseThrow();
        List<Task> incidentTasks = tasks.findByIncidentId(incident.id);

        switch (input.status()) {
            case "declined" -> {
                allocator.release(task);
                if (incidentTasks.stream().allMatch(
                        item -> item.status.equals("declined"))) {
                    incident.status = "open";
                }
            }
            case "en_route" -> incident.status = "in_progress";
            case "completed" -> {
                if (incidentTasks.stream().allMatch(
                        item -> item.status.equals("completed")
                            || item.status.equals("declined"))) {
                    incident.status = "resolved";
                }
            }
            default -> {
                // No incident status update is needed for this transition.
            }
        }

        incidents.save(incident);
        live.taskChanged(task.ngoId);
        live.incidentChanged(incident.reporterId);
        return dto.task(task);
    }

    // ---------- resources (stock) ----------

    @GetMapping("/resources")
    public List<Map<String, Object>> listResources(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User user = auth.require(header, "ngo", "admin");

        List<Resource> rows = user.role.equals("ngo")
            ? resources.findByNgoId(user.id)
            : resources.findAll();

        List<Map<String, Object>> result = new ArrayList<>();

        for (Resource resource : rows) {
            User ngo = users.findById(resource.ngoId).orElseThrow();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", resource.id);
            row.put("name", resource.name);
            row.put("available", resource.available);
            row.put("allocated", resource.allocated);
            row.put(
                "ngo",
                ngo.orgName != null ? ngo.orgName : ngo.name
            );
            result.add(row);
        }

        return result;
    }

    @PostMapping("/resources")
    public Map<String, Object> addResource(
            @RequestHeader(value = "Authorization", required = false) String header,
            @Valid @RequestBody Requests.ResourceIn input) {
        User user = auth.require(header, "ngo");
        String name = input.name().toLowerCase().replace(" ", "_");

        Resource resource = resources
            .findByNgoIdAndName(user.id, name)
            .orElseGet(() -> {
                Resource newResource = new Resource();
                newResource.ngoId = user.id;
                newResource.name = name;
                return newResource;
            });

        resource.available += input.quantity();
        resources.save(resource);

        return Map.of(
            "id", resource.id,
            "name", resource.name,
            "available", resource.available,
            "allocated", resource.allocated
        );
    }

    // Public warning creation is disabled here.
    // Official public warnings come from the Sachet feed.

    @GetMapping("/alerts")
    public List<Map<String, Object>> listAlerts(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header);

        List<Map<String, Object>> result = new ArrayList<>();

        for (Alert alert : alerts.findTop10ByOrderByCreatedAtDesc()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", alert.id);
            row.put("message", alert.message);
            row.put("message_kn", alert.messageKn);
            row.put("language", alert.language);
            row.put("alert_type", alert.alertType);
            row.put("priority", alert.priority);
            row.put("target_area", alert.targetArea);
            row.put(
                "expires_at",
                alert.expiresAt == null ? null : alert.expiresAt.toString()
            );
            row.put("created_at", alert.createdAt.toString());
            result.add(row);
        }

        return result;
    }

    // ---------- dashboard numbers ----------

    @GetMapping("/stats")
    public Map<String, Object> stats(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User user = auth.require(header);
        Map<String, Object> result = new LinkedHashMap<>();

        if (user.role.equals("admin")) {
            result.put("users", users.countByRole("user"));
            result.put("ngos", users.countByRole("ngo"));
            result.put("active_incidents", incidents.countByStatusIn(ACTIVE));
            result.put(
                "resources",
                resources.findAll().stream()
                    .mapToInt(resource -> resource.available)
                    .sum()
            );
        } else if (user.role.equals("ngo")) {
            List<Resource> ngoResources = resources.findByNgoId(user.id);
            int allocated = ngoResources.stream()
                .mapToInt(resource -> resource.allocated)
                .sum();
            int total = Math.max(
                1,
                ngoResources.stream()
                    .mapToInt(resource -> resource.available + resource.allocated)
                    .sum()
            );

            result.put(
                "active_tasks",
                tasks.countByNgoIdAndStatusIn(
                    user.id, List.of("accepted", "en_route")
                )
            );
            result.put(
                "pending",
                tasks.countByNgoIdAndStatus(user.id, "assigned")
            );
            result.put("capacity", Math.round(100.0 * allocated / total));
        } else {
            result.put(
                "open_requests",
                incidents.countByReporterIdAndStatusIn(user.id, ACTIVE)
            );
        }

        return result;
    }

    // ---------- existing historical insights ----------

    @GetMapping("/insights")
    public Map<String, Object> insights(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header);

        List<HistoricalEvent> events = history.findAll();
        if (events.isEmpty()) {
            throw new ResponseStatusException(
                HttpStatus.NOT_FOUND, "No historical data found"
            );
        }

        int lastYear = events.stream()
            .mapToInt(event -> event.year)
            .max()
            .orElse(0);

        Map<String, Integer> counts = new HashMap<>();
        Map<String, Integer> deathsByType = new HashMap<>();
        TreeMap<Integer, int[]> years = new TreeMap<>();

        for (HistoricalEvent event : events) {
            counts.merge(event.type, 1, Integer::sum);

            int[] totals = years.computeIfAbsent(event.year, year -> new int[2]);
            totals[0] += event.deaths;
            totals[1] += event.injuries;

            if (event.year >= lastYear - 2) {
                deathsByType.merge(event.type, event.deaths, Integer::sum);
            }
        }

        List<String> rankedTypes = new ArrayList<>(deathsByType.keySet());
        rankedTypes.sort(
            (left, right) -> deathsByType.get(right) - deathsByType.get(left)
        );

        List<Map<String, Object>> byType = new ArrayList<>();
        counts.entrySet()
            .stream()
            .sorted((left, right) -> right.getValue() - left.getValue())
            .forEach(entry -> byType.add(Map.of(
                "type", Dto.title(entry.getKey()),
                "percent", Math.round(
                    100.0 * entry.getValue() / events.size()
                )
            )));

        List<Map<String, Object>> byYear = new ArrayList<>();
        years.forEach((year, totals) -> byYear.add(Map.of(
            "year", year,
            "deaths", totals[0],
            "injuries", totals[1]
        )));

        List<Map<String, Object>> forecast = new ArrayList<>();
        for (String type : IncidentController.TYPES) {
            int rank = rankedTypes.indexOf(type);
            String risk = rank == 0
                ? "High"
                : rank > 0 && rank < 3
                    ? "Medium"
                    : "Low";

            forecast.add(Map.of(
                "type", Dto.title(type),
                "risk", risk
            ));
        }

        List<Map<String, Object>> recent = new ArrayList<>();
        events.stream()
            .sorted(
                Comparator.comparingInt((HistoricalEvent event) -> event.year)
                    .thenComparingLong(event -> event.id)
                    .reversed()
            )
            .limit(3)
            .forEach(event -> recent.add(Map.of(
                "id", event.id,
                "title", Dto.title(event.type) + " – " + event.region,
                "year", event.year,
                "deaths", event.deaths
            )));

        List<Map<String, Object>> historicalEvents = events.stream()
            .sorted(
                Comparator.comparingInt((HistoricalEvent event) -> event.year)
                    .thenComparingLong(event -> event.id)
                    .reversed()
            )
            .map(event -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", event.id);
                row.put("year", event.year);
                row.put("type", Dto.title(event.type));
                row.put("region", event.region);
                row.put("deaths", event.deaths);
                row.put("injuries", event.injuries);
                row.put("loss_musd", event.lossMusd);
                row.put("area_km2", event.areaKm2);
                return row;
            })
            .toList();

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put(
            "deaths",
            events.stream().mapToInt(event -> event.deaths).sum()
        );
        totals.put(
            "injured",
            events.stream().mapToInt(event -> event.injuries).sum()
        );
        totals.put(
            "loss_billion",
            Math.round(
                events.stream().mapToDouble(event -> event.lossMusd).sum()
                    / 100.0
            ) / 10.0
        );
        totals.put(
            "area_km2",
            Math.round(
                events.stream().mapToDouble(event -> event.areaKm2).sum()
            )
        );

        Map<String, Object> liveStats = Map.of(
            "open", incidents.countByStatusIn(ACTIVE),
            "critical",
            incidents.countBySeverityAndStatusIn("Critical", ACTIVE)
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totals", totals);
        result.put("by_type", byType);
        result.put("by_year", byYear);
        result.put("recent", recent);
        result.put("historical_events", historicalEvents);
        result.put(
            "historical_data_note",
            "Records may include generated demo data. Confirm historical facts "
                + "with authoritative sources."
        );
        result.put("forecast", forecast);
        result.put("live", liveStats);
        return result;
    }

    @PostMapping("/admin/retrain")
    public Map<String, Object> retrain(
            @RequestHeader(value = "Authorization", required = false) String header) {
        auth.require(header, "admin");
        ml.retrain();
        return Map.of("ok", true);
    }
}