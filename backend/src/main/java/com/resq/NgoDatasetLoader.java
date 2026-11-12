package com.resq;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Loads the sample NGO dataset (ngos.csv) as NGO accounts + stock. Skips NGOs that already exist. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class NgoDatasetLoader implements ApplicationRunner {
    private static final List<String> KITS = List.of("medical_kits", "food_kits", "clothing_kits", "ambulances");
    private final UserRepo users;
    private final ResourceRepo resources;
    private final Auth auth;

    public NgoDatasetLoader(UserRepo users, ResourceRepo resources, Auth auth) {
        this.users = users;
        this.resources = resources;
        this.auth = auth;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        int added = 0;
        int locationsUpdated = 0;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new ClassPathResource("ngos.csv").getInputStream(), StandardCharsets.UTF_8))) {
            r.readLine();                                                // header
            String line, pw = null;
            while ((line = r.readLine()) != null) {
                if (line.isBlank()) continue;
                String[] c = parseCsvLine(line);
                if (c.length < 10) continue;
                String email = c[0].trim();
                User u = users.findByEmail(email).orElse(null);
                boolean isNew = u == null;
                if (!isNew && !"ngo".equalsIgnoreCase(u.role)) continue;
                if (isNew) {
                    if (pw == null) pw = auth.hash("ngo123");
                    u = new User();
                    u.email = email;
                    u.passwordHash = pw;
                    u.role = "ngo";
                }
                String orgName = c[1].trim();
                String city = c[2].trim();
                if (isNew) {
                    u.name = orgName + " Admin";
                    u.orgName = orgName;
                }
                boolean locationChanged = false;
                if (u.locationName == null || u.locationName.isBlank()) {
                    u.locationName = c[3].trim();
                    locationChanged = true;
                }
                Double[] coords = cityCoords(city);
                if (coords != null && (u.lat == null || u.lon == null)) {
                    u.lat = coords[0];
                    u.lon = coords[1];
                    locationChanged = true;
                }
                if (isNew || locationChanged) {
                    u = users.save(u);
                    if (isNew) added++;
                    else locationsUpdated++;
                }
                if (isNew) {
                    for (int i = 0; i < KITS.size(); i++) {
                        Resource s = new Resource();
                        s.ngoId = u.id;
                        s.name = KITS.get(i);
                        s.available = Integer.parseInt(c[5 + i].trim());
                        resources.save(s);
                    }
                }
            }
        }
        if (added > 0) System.out.println("NGO dataset: added " + added + " NGOs (password ngo123)");
        if (locationsUpdated > 0) {
            System.out.println("NGO dataset: restored map locations for " + locationsUpdated + " existing NGOs");
        }
    }

    static String[] parseCsvLine(String line) {
        String[] values = new String[10];
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        int idx = 0;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                values[idx++] = cur.toString();
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        values[idx++] = cur.toString();
        String[] out = new String[idx];
        System.arraycopy(values, 0, out, 0, idx);
        return out;
    }

    static Double[] cityCoords(String city) {
        String normalizedCity = city.replaceFirst(
                "-(AndhraPradesh|Karnataka|Kerala|TamilNadu|Telangana|Puducherry)$", "");
        return switch (normalizedCity) {
            case "Delhi" -> new Double[] {28.6139, 77.2090};
            case "Mumbai" -> new Double[] {19.0760, 72.8777};
            case "Kolkata" -> new Double[] {22.5726, 88.3639};
            case "Bengaluru" -> new Double[] {12.9716, 77.5946};
            case "Chennai" -> new Double[] {13.0827, 80.2707};
            case "Hyderabad" -> new Double[] {17.3850, 78.4867};
            case "Pune" -> new Double[] {18.5204, 73.8567};
            case "Lucknow" -> new Double[] {26.8467, 80.9462};
            case "Jaipur" -> new Double[] {26.9124, 75.7873};
            case "Ahmedabad" -> new Double[] {23.0225, 72.5714};
            case "Patna" -> new Double[] {25.5941, 85.1376};
            case "Raipur" -> new Double[] {21.2514, 81.6296};
            case "Nagpur" -> new Double[] {21.1458, 79.0882};
            case "Surat" -> new Double[] {21.1702, 72.8311};
            case "Visakhapatnam" -> new Double[] {17.6868, 83.2185};
            case "Bhopal" -> new Double[] {23.2599, 77.4126};
            case "Indore" -> new Double[] {22.7196, 75.8577};
            case "Ranchi" -> new Double[] {23.3441, 85.3096};
            case "Guwahati" -> new Double[] {26.1445, 91.7362};
            case "Srinagar" -> new Double[] {34.0837, 74.7973};
            case "Amritsar" -> new Double[] {31.6340, 74.8723};
            case "Anantapur" -> new Double[] {14.6819, 77.6006};
            case "Ballari" -> new Double[] {15.1394, 76.9214};
            case "Belagavi" -> new Double[] {15.8497, 74.4977};
            case "Bhubaneswar" -> new Double[] {20.2961, 85.8245};
            case "Coimbatore" -> new Double[] {11.0168, 76.9558};
            case "Cuttack" -> new Double[] {20.4625, 85.8830};
            case "Dehradun" -> new Double[] {30.3165, 78.0322};
            case "Erode" -> new Double[] {11.3410, 77.7172};
            case "Guntur" -> new Double[] {16.3067, 80.4365};
            case "Hubballi" -> new Double[] {15.3647, 75.1240};
            case "Kakinada" -> new Double[] {16.9891, 82.2475};
            case "Kalaburagi" -> new Double[] {17.3297, 76.8343};
            case "Kannur" -> new Double[] {11.8745, 75.3704};
            case "Karimnagar" -> new Double[] {18.4386, 79.1288};
            case "Kochi" -> new Double[] {9.9312, 76.2673};
            case "Kollam" -> new Double[] {8.8932, 76.6141};
            case "Kottayam" -> new Double[] {9.5916, 76.5222};
            case "Kozhikode" -> new Double[] {11.2588, 75.7804};
            case "Kurnool" -> new Double[] {15.8281, 78.0373};
            case "Madurai" -> new Double[] {9.9252, 78.1198};
            case "Mangaluru" -> new Double[] {12.9141, 74.8560};
            case "Mysuru" -> new Double[] {12.2958, 76.6394};
            case "Nellore" -> new Double[] {14.4426, 79.9865};
            case "Nizamabad" -> new Double[] {18.6725, 78.0941};
            case "Palakkad" -> new Double[] {10.7867, 76.6548};
            case "Puducherry" -> new Double[] {11.9416, 79.8083};
            case "Rajahmundry" -> new Double[] {17.0005, 81.8040};
            case "Salem" -> new Double[] {11.6643, 78.1460};
            case "Shivamogga" -> new Double[] {13.9299, 75.5681};
            case "Thanjavur" -> new Double[] {10.7870, 79.1378};
            case "Thiruvananthapuram" -> new Double[] {8.5241, 76.9366};
            case "Thrissur" -> new Double[] {10.5276, 76.2144};
            case "Tiruchirappalli" -> new Double[] {10.7905, 78.7047};
            case "Tirunelveli" -> new Double[] {8.7139, 77.7567};
            case "Tirupati" -> new Double[] {13.6288, 79.4192};
            case "Udupi" -> new Double[] {13.3409, 74.7421};
            case "Vellore" -> new Double[] {12.9165, 79.1325};
            case "Vijayawada" -> new Double[] {16.5062, 80.6480};
            case "Warangal" -> new Double[] {17.9689, 79.5941};
            default -> null;
        };
    }
}