package com.resq;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** NASA EONET (events), NASA FIRMS (fire hotspots), NASA POWER (daily weather history) -> database. */
@Service
public class NasaService {
    private final ApiClient http;
    private final DisasterEventRepo events;
    private final PowerDailyRepo power;
    private final ObjectMapper om = new ObjectMapper();
    private final String firmsKey;
    private final String firmsSensor;
    private final String bbox;          // west,south,east,north
    private final String eonetBbox;     // west,south,east,north

    public NasaService(ApiClient http, DisasterEventRepo events, PowerDailyRepo power,
                       @Value("${nasa.firms.map-key:}") String firmsKey,
                       @Value("${resq.firms.sensor:VIIRS_NOAA21_NRT}") String firmsSensor,
                       @Value("${resq.region.bbox}") String bbox,
                       @Value("${resq.eonet.bbox:-180,-90,180,90}") String eonetBbox) {
        this.http = http;
        this.events = events;
        this.power = power;
        this.firmsKey = firmsKey;
        this.firmsSensor = firmsSensor;
        this.bbox = bbox;
        this.eonetBbox = eonetBbox;
    }

    private static final Map<String, String> EONET_ALIAS = Map.of(
            "floods", "flood", "severeStorms", "cyclone", "landslides", "landslide",
            "earthquakes", "earthquake", "wildfires", "fire");

    // ---------------------------------------------------------------- EONET
    /** status = open | closed | all, days = how far back. Returns how many NEW rows were saved. */
    public int syncEonet(String status, int days) throws Exception {
        String[] bounds = eonetBbox.split(",");
        String url = "https://eonet.gsfc.nasa.gov/api/v3/events?status="
                + status + "&days=" + days
                + "&bbox=" + bounds[0] + "," + bounds[1] + "," + bounds[2] + "," + bounds[3];

        String body = http.getJson(url);
        JsonNode root = om.readTree(body);
        if (!root.path("events").isArray()) {
            throw new IllegalStateException("EONET returned an unexpected event-list response");
        }
        int added = 0;
        for (JsonNode event : root.path("events")) {
            JsonNode geometries = event.path("geometry");
            if (!geometries.isArray() || geometries.isEmpty()) continue;

            JsonNode geometry = geometries.get(geometries.size() - 1);
            double[] point = centre(geometry);
            if (point == null) continue;

            String id = event.path("id").asText("");
            if (id.isBlank()) continue;

            DisasterEvent record = events.findBySourceAndExternalId("EONET", id).orElse(null);
            if (record == null) {
                record = new DisasterEvent();
                record.source = "EONET";
                record.externalId = id;
                added++;
            }

            record.title = event.path("title").asText();
            record.category = event.path("categories").path(0).path("id").asText("other");
            record.lon = point[0];
            record.lat = point[1];
            record.eventTime = parseTime(geometry.path("date").asText());
            record.status = event.path("closed").isNull() || event.path("closed").isMissingNode()
                    ? "open" : "closed";
            record.magnitude = geometry.path("magnitudeValue").isNumber()
                    ? geometry.path("magnitudeValue").asDouble() : null;
            record.url = event.path("link").asText();
            record.description = event.path("description").asText(null);
            record.imageUrl = httpsUrl(event.path("image").asText(null));
            record.impactSummary = null;
            record.affectedArea = null;
            record.sourceUpdatedAt = null;
            record.fetchedAt = Instant.now();
            events.save(record);
        }
        return added;
    }

    /** Point -> its own coordinates; Polygon -> average of the first ring. Returns [lon, lat]. */
    private static double[] centre(JsonNode g) {
        JsonNode coordinates = g.path("coordinates");
        String type = g.path("type").asText();
        if ("Point".equals(type)) return validPoint(coordinates);

        JsonNode ring = "MultiPolygon".equals(type)
                ? coordinates.path(0).path(0)
                : coordinates.path(0);
        if (!("Polygon".equals(type) || "MultiPolygon".equals(type))
                || !ring.isArray() || ring.isEmpty()) return null;

        double longitudeSum = 0;
        double latitudeSum = 0;
        for (JsonNode position : ring) {
            double[] point = validPoint(position);
            if (point == null) return null;
            longitudeSum += point[0];
            latitudeSum += point[1];
        }
        return new double[] { longitudeSum / ring.size(), latitudeSum / ring.size() };
    }

    private static double[] validPoint(JsonNode coordinates) {
        if (!coordinates.isArray() || coordinates.size() < 2
                || !coordinates.get(0).isNumber() || !coordinates.get(1).isNumber()) return null;
        double longitude = coordinates.get(0).asDouble();
        double latitude = coordinates.get(1).asDouble();
        if (!Double.isFinite(longitude) || !Double.isFinite(latitude)
                || longitude < -180 || longitude > 180 || latitude < -90 || latitude > 90) return null;
        return new double[] { longitude, latitude };
    }

    private static Instant parseTime(String s) {
        try { return Instant.parse(s); } catch (Exception e) { return null; }
    }

    private static String httpsUrl(String value) {
        return value != null && value.startsWith("https://") ? value : null;
    }

    public static String ourType(String eonetCategory) { return EONET_ALIAS.getOrDefault(eonetCategory, eonetCategory); }

    // ---------------------------------------------------------------- FIRMS
    /** Active-fire hotspots (VIIRS) for the last 1-5 days. Needs a free MAP_KEY. Skips low-confidence points. */
    public int syncFirms(int days) {
        if (firmsKey.isBlank()) { System.out.println("FIRMS skipped: set FIRMS_MAP_KEY (free at firms.modaps.eosdis.nasa.gov/api/map_key)"); return 0; }
        String url = "https://firms.modaps.eosdis.nasa.gov/api/area/csv/" + firmsKey + "/" + firmsSensor + "/" + bbox + "/" + Math.max(1, Math.min(days, 5));
        String[] lines = http.get(url).split("\\r?\\n");
        if (lines.length < 2 || !lines[0].contains("latitude")) { System.out.println("FIRMS answer: " + lines[0]); return 0; }
        List<String> head = Arrays.asList(lines[0].split(","));
        int iLat = head.indexOf("latitude"), iLon = head.indexOf("longitude"), iDate = head.indexOf("acq_date"),
            iTime = head.indexOf("acq_time"), iConf = head.indexOf("confidence"), iFrp = head.indexOf("frp");

        Set<String> known = events.findBySourceAndEventTimeAfter("FIRMS", Instant.now().minus(Duration.ofDays(7)))
                .stream().map(e -> e.externalId).collect(Collectors.toSet());
        List<DisasterEvent> fresh = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] c = lines[i].split(",");
            if (c.length <= Math.max(iFrp, iConf)) continue;
            if (c[iConf].trim().equalsIgnoreCase("l")) continue;                    // low confidence
            String hhmm = String.format("%4s", c[iTime].trim()).replace(' ', '0');
            String id = c[iLat] + "_" + c[iLon] + "_" + c[iDate] + "_" + hhmm;
            if (!known.add(id)) continue;
            DisasterEvent d = new DisasterEvent();
            d.source = "FIRMS";
            d.externalId = id;
            d.title = "Fire hotspot";
            d.category = "wildfires";
            d.lat = Double.parseDouble(c[iLat]);
            d.lon = Double.parseDouble(c[iLon]);
            d.eventTime = LocalDateTime.parse(c[iDate] + "T" + hhmm.substring(0, 2) + ":" + hhmm.substring(2), DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC);
            d.status = "open";
            d.magnitude = Double.parseDouble(c[iFrp]);
            d.url = "https://firms.modaps.eosdis.nasa.gov/map/";
            fresh.add(d);
        }
        fresh.sort((a, b) -> Double.compare(b.magnitude, a.magnitude));
        if (fresh.size() > 3000) fresh = fresh.subList(0, 3000);                      // keep the strongest fires only
        events.saveAll(fresh);
        return fresh.size();
    }

    // ---------------------------------------------------------------- POWER
    private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

    /** Daily rain / temperature / humidity / wind for one point. Saves only days not already stored. */
    public int syncPower(double lat, double lon, LocalDate from, LocalDate to) throws Exception {
        lat = Math.round(lat * 100) / 100.0;
        lon = Math.round(lon * 100) / 100.0;
        String url = "https://power.larc.nasa.gov/api/temporal/daily/point?parameters=PRECTOTCORR,T2M,RH2M,WS10M"
                + "&community=RE&format=JSON&longitude=" + lon + "&latitude=" + lat
                + "&start=" + from.format(YMD) + "&end=" + to.format(YMD);
        JsonNode p = om.readTree(http.get(url)).path("properties").path("parameter");
        Set<LocalDate> have = power.findByLatAndLonAndObsDateGreaterThanEqualOrderByObsDate(lat, lon, from)
                .stream().map(r -> r.obsDate).collect(Collectors.toSet());
        List<PowerDaily> rows = new ArrayList<>();
        for (Iterator<String> it = p.path("T2M").fieldNames(); it.hasNext(); ) {
            String day = it.next();
            LocalDate d = LocalDate.parse(day, YMD);
            if (have.contains(d)) continue;
            PowerDaily r = new PowerDaily();
            r.lat = lat;
            r.lon = lon;
            r.obsDate = d;
            r.rainMm = val(p, "PRECTOTCORR", day);
            r.tempC = val(p, "T2M", day);
            r.humidity = val(p, "RH2M", day);
            r.windMs = val(p, "WS10M", day);
            rows.add(r);
        }
        power.saveAll(rows);
        return rows.size();
    }

    private static Double val(JsonNode p, String name, String day) {
        double v = p.path(name).path(day).asDouble(-999);
        return v <= -998 ? null : v;                                                  // POWER uses -999 for "no data"
    }
}
