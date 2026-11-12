package com.resq;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final Auth auth;
    private final Dto dto;
    private final IncidentRepo incidents;
    private final DuplicateDetectionService duplicates;
    private final ReportVerificationRepo verificationLog;
    private final ShortageAlertService shortages;
    private final PreparednessService preparedness;
    private final SimulationScenarioRepo simulations;
    private final MlClient ml;
    private final RoadHazardRepo hazards;

    public AdminController(Auth auth, Dto dto, IncidentRepo incidents, DuplicateDetectionService duplicates,
                           ReportVerificationRepo verificationLog, ShortageAlertService shortages,
                           PreparednessService preparedness, SimulationScenarioRepo simulations, MlClient ml,
                           RoadHazardRepo hazards) {
        this.auth = auth;
        this.dto = dto;
        this.incidents = incidents;
        this.duplicates = duplicates;
        this.verificationLog = verificationLog;
        this.shortages = shortages;
        this.preparedness = preparedness;
        this.simulations = simulations;
        this.ml = ml;
        this.hazards = hazards;
    }

    @GetMapping("/incidents/{id}/duplicates")
    public List<Map<String, Object>> duplicateCandidates(@RequestHeader(value = "Authorization", required = false) String h,
                                                         @PathVariable Long id) {
        auth.require(h, "admin");
        Incident report = incidents.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return duplicates.findCandidates(report, incidents.findAllByOrderBySeverityScoreDesc()).stream()
                .map(duplicates::toJson).collect(Collectors.toList());
    }

    @PostMapping("/incidents/{id}/verify")
    public Map<String, Object> verify(@RequestHeader(value = "Authorization", required = false) String h,
                                      @PathVariable Long id, @RequestBody(required = false) Requests.VerifyIn in) {
        User admin = auth.require(h, "admin");
        Incident i = incidents.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        i.verificationStatus = "verified";
        incidents.save(i);
        logAction(admin, i.id, null, "verified", 1.0, in != null ? in.reason() : "Administrator verified report");
        return dto.incident(i);
    }

    @PostMapping("/incidents/{id}/reject")
    public Map<String, Object> reject(@RequestHeader(value = "Authorization", required = false) String h,
                                      @PathVariable Long id, @RequestBody(required = false) Requests.VerifyIn in) {
        User admin = auth.require(h, "admin");
        Incident i = incidents.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        i.verificationStatus = "rejected";
        i.status = "resolved";
        incidents.save(i);
        logAction(admin, i.id, null, "rejected", 0, in != null ? in.reason() : "Administrator rejected report");
        return dto.incident(i);
    }

    @PostMapping("/incidents/merge")
    public Map<String, Object> merge(@RequestHeader(value = "Authorization", required = false) String h,
                                     @Valid @RequestBody Requests.MergeIn in) {
        User admin = auth.require(h, "admin");
        Incident primary = incidents.findById(in.primaryId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Primary incident not found"));
        List<Long> merged = new ArrayList<>();
        for (Long mid : in.mergeIds()) {
            if (mid.equals(primary.id)) continue;
            Incident other = incidents.findById(mid).orElse(null);
            if (other == null) continue;
            other.incidentGroupId = primary.id;
            other.verificationStatus = "duplicate_merged";
            other.status = "resolved";
            incidents.save(other);
            merged.add(other.id);
            logAction(admin, primary.id, other.id, "merged", 1.0, in.reason());
        }
        if (primary.incidentGroupId == null) primary.incidentGroupId = primary.id;
        primary.verificationStatus = "verified";
        incidents.save(primary);
        return Map.of("primary", dto.incident(primary), "merged_ids", merged);
    }

    @GetMapping("/shortages")
    public List<Map<String, Object>> listShortages(@RequestHeader(value = "Authorization", required = false) String h) {
        auth.require(h, "admin");
        return shortages.evaluate();
    }

    @GetMapping("/preparedness")
    public List<Map<String, Object>> preparedness(@RequestHeader(value = "Authorization", required = false) String h,
                                                  @RequestParam(defaultValue = "Kolkata") String city) {
        auth.require(h, "admin");
        return preparedness.recommendations(city);
    }

    @PostMapping("/simulations")
    public Map<String, Object> runSimulation(@RequestHeader(value = "Authorization", required = false) String h,
                                             @Valid @RequestBody Requests.SimulationIn in) {
        User admin = auth.require(h, "admin");
        Map<String, Object> config = Dto.parseObjectMap(in.configJson());
        Map<String, Object> baseline = ml.simulate(config);
        Map<String, Object> alt = Map.of("note", "No alternative scenario supplied");
        if (config.get("alternative") instanceof Map<?, ?> altMap) {
            @SuppressWarnings("unchecked")
            Map<String, Object> altPayload = (Map<String, Object>) altMap;
            alt = ml.simulate(altPayload);
        }
        SimulationScenario s = new SimulationScenario();
        s.name = in.name();
        s.scenarioType = String.valueOf(config.getOrDefault("type", "impact"));
        s.configJson = in.configJson();
        s.baselineResultJson = Dto.json(baseline);
        s.alternativeResultJson = Dto.json(alt);
        s.createdBy = admin.id;
        simulations.save(s);
        return Map.of("id", s.id, "baseline", baseline, "alternative", alt,
                "disclaimer", "Simulated outcomes — not verified historical facts.");
    }

    @GetMapping("/simulations")
    public List<Map<String, Object>> listSimulations(@RequestHeader(value = "Authorization", required = false) String h) {
        auth.require(h, "admin");
        List<Map<String, Object>> out = new ArrayList<>();
        for (SimulationScenario s : simulations.findAllByOrderByCreatedAtDesc()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.id);
            row.put("name", s.name);
            row.put("created_at", s.createdAt.toString());
            out.add(row);
        }
        return out;
    }

    @GetMapping("/simulations/{id}")
    public Map<String, Object> getSimulation(@RequestHeader(value = "Authorization", required = false) String h,
                                             @PathVariable Long id) {
        auth.require(h, "admin");
        SimulationScenario s = simulations.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", s.id);
        out.put("name", s.name);
        out.put("config", Dto.parseObject(s.configJson));
        out.put("baseline", Dto.parseObject(s.baselineResultJson));
        out.put("alternative", Dto.parseObject(s.alternativeResultJson));
        return out;
    }

    @PostMapping("/road-hazards")
    public Map<String, Object> addHazard(@RequestHeader(value = "Authorization", required = false) String h,
                                         @Valid @RequestBody Requests.RoadHazardIn in) {
        User admin = auth.require(h, "admin");
        RoadHazard rh = new RoadHazard();
        rh.hazardType = in.hazardType();
        rh.description = in.description();
        rh.lat = in.lat();
        rh.lon = in.lon();
        rh.locationName = in.locationName() == null || in.locationName().isBlank()
                ? null
                : in.locationName().trim();
        rh.radiusKm = in.radiusKm() == null ? 0.5 : in.radiusKm();
        rh.source = in.source() == null ? "admin" : in.source();
        rh.reportedBy = admin.id;
        rh.updatedAt = Instant.now();
        hazards.save(rh);
        return Map.of("id", rh.id);
    }

    private void logAction(User admin, Long reportId, Long matchedId, String action, double score, String reason) {
        ReportVerification log = new ReportVerification();
        log.reportId = reportId;
        log.matchedReportId = matchedId;
        log.action = action;
        log.similarityScore = score;
        log.reasonsJson = Dto.json(reason != null ? List.of(reason) : List.of());
        log.performedByRole = admin.role;
        log.performedByUserId = admin.id;
        verificationLog.save(log);
    }
}
