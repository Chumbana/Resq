package com.resq;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Rule-based forecast preparedness (not a guaranteed disaster prediction). */
@Service
public class PreparednessService {
    private final OpenMeteoService weatherService;
    private final HistoricalRepo history;

    public PreparednessService(OpenMeteoService weatherService, HistoricalRepo history) {
        this.weatherService = weatherService;
        this.history = history;
    }

    public List<Map<String, Object>> recommendations(String city) {
        Map<String, Object> weather = weatherService.weatherSummary(city, null, null);
        List<Map<String, Object>> out = new ArrayList<>();
        String flood = String.valueOf(weather.getOrDefault("flood_chance", "Unknown"));
        if (flood.toLowerCase().contains("high") || flood.toLowerCase().contains("moderate")) {
            out.add(rec(city, "flood", "food_kits", 200,
                    "Open-Meteo rainfall outlook indicates elevated rain risk; historical flood records suggest pre-positioning food kits.",
                    weather));
            out.add(rec(city, "flood", "medical_kits", 80,
                    "Elevated water-related hazard — medical kits near low-lying wards.",
                    weather));
        }
        long cycloneHistory = history.findAll().stream().filter(e -> "cyclone".equals(e.type)).count();
        if (cycloneHistory > 10) {
            out.add(rec(city, "cyclone", "clothing_kits", 150,
                    "Region has recurring cyclone history in stored records — consider shelter supplies.",
                    weather));
        }
        if (out.isEmpty()) {
            out.add(rec(city, "general", "medical_kits", 30,
                    "No strong forecast signal; maintain baseline medical stock near high-density areas.",
                    weather));
        }
        return out;
    }

    private static Map<String, Object> rec(String city, String hazard, String resource, int qty, String evidence,
                                           Map<String, Object> weather) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("location", city);
        m.put("hazard_type", hazard);
        m.put("resource_type", resource);
        m.put("recommended_quantity", qty);
        m.put("evidence", evidence);
        m.put("forecast_source", weather.getOrDefault("source", "unavailable"));
        m.put("disclaimer", "Preparedness suggestion only — not a verified disaster prediction.");
        return m;
    }
}
