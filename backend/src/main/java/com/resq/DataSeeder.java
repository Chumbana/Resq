package com.resq;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

/** Seeds location placeholders on startup and optionally adds demo accounts to an empty database. */
@Component
@Order(1)
public class DataSeeder implements ApplicationRunner {
    private static final String[] REGIONS = {"Riverside Area", "Coastal Region", "Green Valley", "West Colony", "Hill District", "Delta Basin"};
    private final UserRepo users;
    private final ResourceRepo resources;
    private final HistoricalRepo history;
    private final IncidentRepo incidents;
    private final AlertRepo alerts;
    private final ShelterRepo shelters;
    private final RoadHazardRepo roadHazards;
    private final Auth auth;
    private final MlClient ml;
    private final String demoPassword;

    public DataSeeder(UserRepo users, ResourceRepo resources, HistoricalRepo history, IncidentRepo incidents,
                      AlertRepo alerts, ShelterRepo shelters, RoadHazardRepo roadHazards, Auth auth, MlClient ml,
                      @Value("${RESQ_DEMO_PASSWORD:}") String demoPassword) {
        this.users = users;
        this.resources = resources;
        this.history = history;
        this.incidents = incidents;
        this.alerts = alerts;
        this.shelters = shelters;
        this.roadHazards = roadHazards;
        this.auth = auth;
        this.ml = ml;
        this.demoPassword = demoPassword;
    }

    private User addUser(String name, String email, String pw, String role, String org, Double lat, Double lon) {
        User u = new User();
        u.name = name;
        u.email = email;
        u.passwordHash = auth.hash(pw);
        u.role = role;
        u.orgName = org;
        u.lat = lat;
        u.lon = lon;
        return users.save(u);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (shelters.count() == 0) {
            Shelter s1 = new Shelter();
            s1.name = "Salt Lake Relief Camp";
            s1.facilityType = "evacuation_shelter";
            s1.lat = 22.586;
            s1.lon = 88.417;
            s1.capacity = 500;
            s1.occupancy = 120;
            s1.facilities = "water,medical,food";
            s1.accessibility = "wheelchair_ramp";
            s1.source = "Demo placeholder — replace with locally verified shelter data";
            shelters.save(s1);
            Shelter s2 = new Shelter();
            s2.name = "Howrah Safe Point";
            s2.facilityType = "assistance_point";
            s2.lat = 22.595;
            s2.lon = 88.263;
            s2.capacity = 300;
            s2.occupancy = 45;
            s2.facilities = "water,charging";
            s2.accessibility = "ground_floor";
            s2.source = "Demo placeholder — replace with locally verified shelter data";
            shelters.save(s2);
        }
        if (roadHazards.count() == 0) {
            RoadHazard rh = new RoadHazard();
            rh.hazardType = "flooded_road";
            rh.description = "Sample waterlogging report near VIP crossing";
            rh.lat = 22.565;
            rh.lon = 88.352;
            rh.radiusKm = 0.8;
            rh.source = "demo";
            roadHazards.save(rh);
        }
        if (users.count() > 0) return;
        if (demoPassword == null || demoPassword.isBlank()) {
            System.out.println("Demo seed skipped: configure RESQ_DEMO_PASSWORD to enable demo accounts.");
            return;
        }
        Random rnd = new Random(7);
        User admin = addUser("Admin", "admin@resq.com", demoPassword, "admin", null, null, null);
        User rohan = addUser("Rohan Sharma", "user@resq.com", demoPassword, "user", null, null, null);
        List<User> ngos = List.of(
                addUser("Hope Admin", "ngo@resq.com", demoPassword, "ngo", "Hope Foundation", 22.58, 88.37),
                addUser("Red Aid", "ngo2@resq.com", demoPassword, "ngo", "Red Aid Society", 22.50, 88.30),
                addUser("Relief Corps", "ngo3@resq.com", demoPassword, "ngo", "Relief Corps", 22.65, 88.45));
        for (User n : ngos)
            for (String name : List.of("medical_kits", "food_kits", "clothing_kits", "ambulances")) {
                Resource r = new Resource();
                r.ngoId = n.id;
                r.name = name;
                r.available = name.equals("ambulances") ? 2 + rnd.nextInt(5) : 60 + rnd.nextInt(200);
                resources.save(r);
            }

        for (int i = 0; i < 120; i++) {                    // 10 years of random history
            HistoricalEvent e = new HistoricalEvent();
            e.year = 2016 + rnd.nextInt(10);
            e.type = IncidentController.TYPES.get(new int[]{0, 0, 0, 1, 1, 2, 3, 4, 4, 0}[rnd.nextInt(10)]);
            e.region = REGIONS[rnd.nextInt(REGIONS.length)];
            e.deaths = rnd.nextInt(26);
            e.injuries = 5 + rnd.nextInt(56);
            e.lossMusd = Math.round((1 + rnd.nextDouble() * 39) * 10) / 10.0;
            e.areaKm2 = Math.round((20 + rnd.nextDouble() * 280) * 10) / 10.0;
            history.save(e);
        }

        Alert al = new Alert();
        al.message = "Heavy rain expected in the next 6 hours. Avoid unnecessary travel.";
        al.targetArea = "All Affected Areas";
        al.createdBy = admin.id;
        alerts.save(al);

        try {                                              // demo incidents are scored by the Python AI
            for (int i = 0; i < 6; i++) {
                String kind = IncidentController.TYPES.get(rnd.nextInt(5));
                int people = 10 + rnd.nextInt(390), urg = 1 + rnd.nextInt(3), blocked = rnd.nextInt(2);
                double hazard = Math.round((1 + rnd.nextDouble() * 9) * 10) / 10.0;
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("type", kind);
                f.put("people_affected", people);
                f.put("urgency", urg);
                f.put("hazard_intensity", hazard);
                f.put("pop_density", 500 + rnd.nextInt(14500));
                f.put("road_blocked", blocked);
                f.put("hours_since_start", rnd.nextInt(24));
                Map<String, Object> ai = ml.predict(f);
                Incident inc = new Incident();
                inc.reporterId = rohan.id;
                inc.type = kind;
                inc.area = REGIONS[rnd.nextInt(REGIONS.length)];
                inc.description = "Demo incident";
                inc.lat = 22.57 + (rnd.nextDouble() - 0.5) * 0.3;
                inc.lon = 88.36 + (rnd.nextDouble() - 0.5) * 0.3;
                inc.peopleAffected = people;
                inc.urgency = new String[]{"Low", "Medium", "High"}[urg - 1];
                inc.hazardIntensity = hazard;
                inc.roadBlocked = blocked == 1;
                inc.severity = (String) ai.get("severity");
                inc.severityScore = ((Number) ai.get("score")).doubleValue();
                inc.confidence = ((Number) ai.get("confidence")).doubleValue();
                inc.needsJson = Dto.json(ai.get("needs"));
                incidents.save(inc);
            }
        } catch (Exception e) {
            System.out.println("!! Demo incidents skipped because the AI service is not running. "
                    + "Start ml-service, then delete the backend/data folder and restart to get them.");
        }
        System.out.println("Demo logins: admin@resq.com/admin123  ngo@resq.com/ngo123  user@resq.com/user123");
    }
}
