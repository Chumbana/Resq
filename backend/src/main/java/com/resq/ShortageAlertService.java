package com.resq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Monitors inventory vs open incident needs (confirmed shortages only). */
@Service
public class ShortageAlertService {
    private final IncidentRepo incidents;
    private final ResourceRepo resources;
    private final UserRepo users;

    public ShortageAlertService(IncidentRepo incidents, ResourceRepo resources, UserRepo users) {
        this.incidents = incidents;
        this.resources = resources;
        this.users = users;
    }

    public List<Map<String, Object>> evaluate() {
        Map<String, Integer> demand = new HashMap<>();
        for (Incident i : incidents.findByStatusOrderBySeverityScoreDesc("open")) {
            Dto.parse(i.needsJson).forEach((k, v) -> demand.merge(k, v, Integer::sum));
        }
        Map<String, Integer> supply = new HashMap<>();
        for (Resource r : resources.findAll()) supply.merge(r.name, r.available, Integer::sum);

        List<Map<String, Object>> alerts = new ArrayList<>();
        for (Map.Entry<String, Integer> e : demand.entrySet()) {
            int avail = supply.getOrDefault(e.getKey(), 0);
            if (e.getValue() > avail) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("resource", e.getKey());
                row.put("estimated_demand", e.getValue());
                row.put("available_inventory", avail);
                row.put("shortage", e.getValue() - avail);
                row.put("alert_type", "confirmed_shortage");
                row.put("message", "Open incidents need more " + e.getKey().replace('_', ' ') + " than NGOs currently have free.");
                alerts.add(row);
            }
        }
        for (Resource r : resources.findAll()) {
            if (r.available <= 5 && r.available >= 0) {
                User ngo = users.findById(r.ngoId).orElse(null);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("resource", r.name);
                row.put("ngo", ngo != null ? (ngo.orgName != null ? ngo.orgName : ngo.name) : "Unknown");
                row.put("available_inventory", r.available);
                row.put("alert_type", "low_stock_threshold");
                row.put("message", "Stock at or below threshold for " + r.name.replace('_', ' '));
                alerts.add(row);
            }
        }
        return alerts;
    }
}
