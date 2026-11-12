package com.resq;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Rule-based duplicate detection (recommendation only — never auto-rejects reports). */
@Service
public class DuplicateDetectionService {
    @Value("${resq.duplicate.max-distance-km:3.0}")
    private double maxDistanceKm;
    @Value("${resq.duplicate.max-hours-apart:6}")
    private int maxHoursApart;
    @Value("${resq.duplicate.merge-threshold:0.72}")
    private double mergeThreshold;

    public record Candidate(long reportId, double score, List<String> reasons, boolean conflicting) {}

    public List<Candidate> findCandidates(Incident report, List<Incident> pool) {
        List<Candidate> out = new ArrayList<>();
        for (Incident other : pool) {
            if (other.id.equals(report.id)) continue;
            if (!other.status.equals("open") && !other.status.equals("assigned")) continue;
            double dist = Allocator.haversine(report.lat, report.lon, other.lat, other.lon);
            if (dist > maxDistanceKm) continue;
            long hours = Math.abs(Duration.between(report.createdAt, other.createdAt).toHours());
            if (hours > maxHoursApart) continue;

            List<String> reasons = new ArrayList<>();
            double score = 0;
            if (report.type.equalsIgnoreCase(other.type)) {
                score += 0.35;
                reasons.add("Same disaster category (" + report.type + ")");
            }
            score += Math.max(0, 0.35 * (1 - dist / maxDistanceKm));
            reasons.add(String.format(Locale.US, "Locations %.2f km apart (within %.1f km window)", dist, maxDistanceKm));
            if (hours <= 2) {
                score += 0.15;
                reasons.add("Submitted within 2 hours of each other");
            } else {
                score += 0.08;
                reasons.add("Submitted within " + hours + " hours");
            }
            double textSim = textSimilarity(report.description, other.description);
            if (textSim > 0.3) {
                score += 0.15 * textSim;
                reasons.add(String.format(Locale.US, "Similar description (text similarity %.0f%%)", textSim * 100));
            }
            boolean conflicting = report.type.equalsIgnoreCase(other.type) && textSim < 0.15 && dist < 0.3;
            if (conflicting) reasons.add("Possible conflict: same location but very different descriptions — review manually");
            out.add(new Candidate(other.id, Math.min(1.0, score), reasons, conflicting));
        }
        out.sort(Comparator.comparingDouble(Candidate::score).reversed());
        return out;
    }

    public boolean shouldSuggestMerge(List<Candidate> candidates) {
        return !candidates.isEmpty() && candidates.get(0).score() >= mergeThreshold && !candidates.get(0).conflicting();
    }

    public Map<String, Object> toJson(Candidate c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("report_id", c.reportId());
        m.put("similarity_score", Math.round(c.score() * 1000) / 1000.0);
        m.put("reasons", c.reasons());
        m.put("conflicting", c.conflicting());
        m.put("suggest_merge", c.score() >= mergeThreshold && !c.conflicting());
        return m;
    }

    private static double textSimilarity(String a, String b) {
        Set<String> wa = tokens(a), wb = tokens(b);
        if (wa.isEmpty() || wb.isEmpty()) return 0;
        long inter = wa.stream().filter(wb::contains).count();
        return (2.0 * inter) / (wa.size() + wb.size());
    }

    private static Set<String> tokens(String s) {
        if (s == null || s.isBlank()) return Set.of();
        return java.util.Arrays.stream(s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+"))
                .filter(w -> w.length() > 2).collect(Collectors.toSet());
    }
}
