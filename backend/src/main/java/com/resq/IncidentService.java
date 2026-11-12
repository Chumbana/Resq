package com.resq;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IncidentService {
    private static final Map<String, Integer> URGENCY = Map.of("low", 1, "medium", 2, "high", 3);
    private static final double DEFAULT_HOURS_SINCE_START = 0.0;

    private final IncidentRepo incidents;
    private final MlClient ml;
    private final DuplicateDetectionService duplicates;
    private final ReportVerificationRepo verificationLog;

    public IncidentService(IncidentRepo incidents, MlClient ml, DuplicateDetectionService duplicates,
                           ReportVerificationRepo verificationLog) {
        this.incidents = incidents;
        this.ml = ml;
        this.duplicates = duplicates;
        this.verificationLog = verificationLog;
    }

    public Map<String, Object> createReport(User reporter, Requests.IncidentIn in, String imagePath) {
        String kind = normalizeType(in.type());
        String urgency = in.urgency() == null ? "Medium" : in.urgency();
        Integer urgencyValue = URGENCY.get(urgency.toLowerCase(Locale.ROOT));
        if (urgencyValue == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "urgency must be Low, Medium, or High");
        double hazard = in.hazardIntensity() == null ? 5 : in.hazardIntensity();
        if (!Double.isFinite(hazard) || hazard < 0 || hazard > 10)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "hazard_intensity must be between 0 and 10");
        if (in.peopleAffected() < 1 || in.peopleAffected() > 5000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "people_affected must be between 1 and 5000");
        boolean blocked = Boolean.TRUE.equals(in.roadBlocked());

        Incident i = new Incident();
        if (reporter != null) {
            i.reporterId = reporter.id;
            i.source = "community";
        } else {
            i.source = "community_anonymous";
        }
        i.type = kind;
        i.area = in.area() == null || in.area().isBlank() ? "Unknown area" : in.area();
        i.locationName = in.locationName() == null || in.locationName().isBlank()
                ? i.area
                : in.locationName().trim();
        i.description = in.description() == null ? "" : in.description();
        i.lat = in.lat() == null ? 22.5726 : in.lat();
        i.lon = in.lon() == null ? 88.3639 : in.lon();
        i.peopleAffected = in.peopleAffected();
        i.urgency = Dto.title(urgency.toLowerCase(Locale.ROOT));
        i.hazardIntensity = hazard;
        i.roadBlocked = blocked;
        Map<String, Object> features = buildPredictionFeatures(i, urgencyValue);
        Map<String, Object> ai = ml.predict(features);
        i.severity = (String) ai.get("severity");
        i.severityScore = ((Number) ai.get("score")).doubleValue();
        i.confidence = ((Number) ai.get("confidence")).doubleValue();
        i.needsJson = Dto.json(ai.get("needs"));
        i.severityExplanationJson = Dto.json(ml.severityExplanation(features, ai));
        i.imagePath = imagePath;
        i.verificationStatus = "pending";
        i = incidents.save(i);

        List<DuplicateDetectionService.Candidate> candidates =
                duplicates.findCandidates(i, incidents.findAllByOrderBySeverityScoreDesc());
        List<Map<String, Object>> hints = candidates.stream().limit(5).map(duplicates::toJson).collect(Collectors.toList());
        i.duplicateHintsJson = Dto.json(hints);
        if (duplicates.shouldSuggestMerge(candidates)) {
            i.verificationStatus = "possible_duplicate";
        }
        incidents.save(i);

        for (DuplicateDetectionService.Candidate c : candidates.stream().limit(3).toList()) {
            ReportVerification log = new ReportVerification();
            log.reportId = i.id;
            log.matchedReportId = c.reportId();
            log.action = "duplicate_check";
            log.similarityScore = c.score();
            log.reasonsJson = Dto.json(c.reasons());
            log.performedByRole = "system";
            verificationLog.save(log);
        }
        return Map.of("incident", i, "duplicate_candidates", hints);
    }

    static Map<String, Object> buildPredictionFeatures(Incident incident, Integer urgencyValue) {
        if (incident.type == null || !IncidentController.TYPES.contains(incident.type))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "type must be one of " + IncidentController.TYPES);
        if (urgencyValue == null || urgencyValue < 1 || urgencyValue > 3)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "urgency must be Low, Medium, or High");
        if (incident.peopleAffected < 1 || incident.peopleAffected > 5000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "people_affected must be between 1 and 5000");
        if (!Double.isFinite(incident.hazardIntensity) || incident.hazardIntensity < 0 || incident.hazardIntensity > 10)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "hazard_intensity must be between 0 and 10");
        if (!Double.isFinite(incident.popDensity) || incident.popDensity < 50 || incident.popDensity > 20000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "pop_density must be between 50 and 20000 people per square kilometer");

        Map<String, Object> features = new LinkedHashMap<>();
        features.put("type", incident.type);
        features.put("people_affected", incident.peopleAffected);
        features.put("urgency", urgencyValue);
        features.put("hazard_intensity", incident.hazardIntensity);
        features.put("pop_density", incident.popDensity);
        features.put("road_blocked", incident.roadBlocked ? 1 : 0);
        // The report does not collect hazard onset time; a newly submitted incident starts at hour zero.
        features.put("hours_since_start", DEFAULT_HOURS_SINCE_START);
        return features;
    }

    private static String normalizeType(String type) {
        String kind = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        if (!IncidentController.TYPES.contains(kind))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "type must be one of " + IncidentController.TYPES);
        return kind;
    }
}
