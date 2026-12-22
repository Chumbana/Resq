
package com.resq;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import jakarta.annotation.PreDestroy;

@Service
public class SachetAlertService {

    private static final Logger log = LoggerFactory.getLogger(SachetAlertService.class);

    private static final String SOURCE_URL =
            "https://sachet.ndma.gov.in/cap_public_website/rss/rss_india.xml";

    // Reduced from 100 to 20
    private static final int MAX_FEED_ITEMS = 20;

    // Maximum downloaded XML size: 1 MB
    private static final int MAX_XML_BYTES = 1_000_000;

    // Maximum polygon coordinate points
    private static final int MAX_POLYGON_POINTS = 2000;

    private static final Duration USER_ALERT_VISIBILITY = Duration.ofHours(24);
    private static final Duration STALE_AFTER = Duration.ofMinutes(15);
    private static final double EARTH_RADIUS_KM = 6371.0088;

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    // Reduced from 6 concurrent downloads to 2
    private final ExecutorService capFetchPool =
            Executors.newFixedThreadPool(2);

    private final GeoService geo;

    private volatile List<OfficialAlert> cachedAlerts = List.of();

    private Map<String, OfficialAlert> cachedCapAlerts = new HashMap<>();

    private Map<String, Instant> suppressedCapIdentifiers = new HashMap<>();

    private final Map<String, Instant> failedCapAttempts = new HashMap<>();

    private volatile Instant refreshedAt;
    private volatile String lastError;

    public SachetAlertService(GeoService geo) {
        this.geo = geo;
    }

    @Value("${sachet.alerts.feed-url:" + SOURCE_URL + "}")
    private String feedUrl;

    @Scheduled(
            fixedDelayString = "${sachet.alerts.refresh-ms:300000}",
            initialDelayString = "${sachet.alerts.initial-delay-ms:5000}"
    )
    public synchronized void refresh() {

        try {

            List<FeedEntry> items = parseFeedEntries(fetchXml(feedUrl));

            List<CompletableFuture<CapLoad>> requests = new ArrayList<>();

            Instant retryAfter = Instant.now().minus(Duration.ofMinutes(15));

            List<String> feedUrls = new ArrayList<>();

            for (FeedEntry item : items.stream()
                    .limit(MAX_FEED_ITEMS)
                    .toList()) {

                String link = item.link();

                if (!isSachetUrl(link, "/cap_public_website/FetchXMLFile")) {
                    log.warn("Skipping Sachet feed item with an unexpected CAP URL: {}", link);
                    continue;
                }

                feedUrls.add(link);

                String title = item.title();

                OfficialAlert cached = cachedCapAlerts.get(link);

                boolean retryBoundary = cached != null
                        && !cached.hasGeometry()
                        && !cached.areas.isEmpty()
                        && failedCapAttempts.getOrDefault(link, Instant.EPOCH)
                                .isBefore(retryAfter);

                if (cached != null && !retryBoundary) {

                    requests.add(
                            CompletableFuture.completedFuture(
                                    new CapLoad(link, cached, false)
                            )
                    );

                } else if (failedCapAttempts.getOrDefault(link, Instant.EPOCH)
                        .isAfter(retryAfter)) {

                    requests.add(
                            CompletableFuture.completedFuture(
                                    new CapLoad(link, null, false)
                            )
                    );

                } else {

                    requests.add(CompletableFuture.supplyAsync(() -> {

                        try {
                            return new CapLoad(
                                    link,
                                    loadAlert(link, title),
                                    true
                            );

                        } catch (Exception e) {

                            log.warn(
                                    "Unable to load individual Sachet CAP alert {}: {}",
                                    link,
                                    e.getMessage()
                            );

                            return new CapLoad(link, null, true);
                        }

                    }, capFetchPool));
                }
            }

            List<CapLoad> loaded = requests.stream()
                    .map(CompletableFuture::join)
                    .toList();

            failedCapAttempts.keySet().retainAll(feedUrls);

            Map<String, OfficialAlert> refreshedCapCache = new HashMap<>();

            List<OfficialAlert> refreshedAlerts = new ArrayList<>();

            for (CapLoad load : loaded) {

                OfficialAlert alert = load.alert;

                if (alert == null) {

                    if (load.attempted) {
                        failedCapAttempts.put(load.url, Instant.now());
                    }

                    continue;
                }

                if (!alert.hasGeometry() && !alert.areas.isEmpty()) {

                    if (load.attempted) {
                        failedCapAttempts.put(load.url, Instant.now());
                    }

                } else {

                    failedCapAttempts.remove(load.url);
                }

                refreshedCapCache.put(load.url, alert);

                refreshedAlerts.add(alert);
            }

            AlertSelection selection = selectActiveAlerts(
                    cachedAlerts,
                    refreshedAlerts,
                    suppressedCapIdentifiers,
                    Instant.now()
            );

            suppressedCapIdentifiers = selection.suppressedIdentifiers;

            cachedCapAlerts = refreshedCapCache;

            cachedAlerts = selection.alerts;

            refreshedAt = Instant.now();

            lastError = null;

            log.info(
                    "Loaded {} active public Sachet alerts from {} feed items",
                    cachedAlerts.size(),
                    requests.size()
            );

        } catch (IOException | InterruptedException
                 | ParserConfigurationException | SAXException e) {

            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            lastError = e.getMessage();

            log.error("Unable to refresh the official Sachet alert feed", e);
        }
    }

    public List<Map<String, Object>> allActiveAlerts() {

        requireSuccessfulRefresh();

        Instant now = Instant.now();

        return cachedAlerts.stream()
                .filter(alert -> isActive(alert, now))
                .map(alert -> alert.toMap(false))
                .toList();
    }

    public Map<String, Object> globalFeedStatus() {

        Map<String, Object> status = new LinkedHashMap<>();

        status.put("sachet_source", "NDMA Sachet CAP alert feed");
        status.put("sachet_source_url", SOURCE_URL);

        status.put(
                "sachet_refreshed_at",
                refreshedAt == null ? null : refreshedAt.toString()
        );

        status.put("sachet_stale", isStale(Instant.now()));
        status.put("sachet_refresh_error", lastError);

        return status;
    }

    private void requireSuccessfulRefresh() {

        if (refreshedAt == null) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    lastError == null
                            ? "Official alerts are still loading"
                            : "Official alert feed is unavailable"
            );
        }
    }

    public Map<String, Object> forLocation(
            double latitude,
            double longitude) {

        if (!Double.isFinite(latitude)
                || latitude < -90
                || latitude > 90
                || !Double.isFinite(longitude)
                || longitude < -180
                || longitude > 180) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid latitude/longitude"
            );
        }

        requireSuccessfulRefresh();

        String place = "";

        Instant now = Instant.now();

        if (cachedAlerts.stream().anyMatch(alert ->
                isUserVisible(alert, now)
                        && !alert.hasGeometry()
                        && !alert.areas.isEmpty())) {

            try {

                Object resolvedPlace = geo.reverse(latitude, longitude).get("city");

                if (resolvedPlace != null) {
                    place = resolvedPlace.toString();
                }

            } catch (ResponseStatusException e) {

                log.warn(
                        "Could not reverse-geocode location for Sachet alert matching: {}",
                        e.getMessage()
                );
            }
        }

        final String placeName = place;

        List<Map<String, Object>> matching = cachedAlerts.stream()
                .filter(alert -> isUserVisible(alert, now))
                .filter(alert ->
                        alert.matches(latitude, longitude)
                                || (!alert.hasGeometry()
                                && alert.matchesPlace(placeName))
                )
                .map(alert -> alert.toMap(!alert.hasGeometry()))
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();

        result.put("source", "NDMA Sachet CAP alert feed");
        result.put("source_url", SOURCE_URL);
        result.put("updated_at", refreshedAt.toString());
        result.put("stale", isStale(Instant.now()));
        result.put("matching_alerts", matching);

        result.put(
                "note",
                "Alerts use CAP circles/boundaries when available; otherwise ResQ may match the alert area name to a reverse-geocoded city. Verify coverage in the official alert. This does not replace official emergency notifications."
        );

        return result;
    }

    @PreDestroy
    public void stopCapFetcher() {
        capFetchPool.shutdownNow();
    }

    private OfficialAlert loadAlert(
            String capUrl,
            String feedTitle) {

        try {

            Document cap = parseXml(fetchXml(capUrl));

            Element root = cap.getDocumentElement();

            String messageType = text(root, "msgType");

            Element info = descendants(root, "info").stream()
                    .filter(element ->
                            text(element, "language")
                                    .toLowerCase(Locale.ROOT)
                                    .startsWith("en")
                    )
                    .findFirst()
                    .orElseGet(() -> firstDescendant(root, "info"));

            if (info == null && !"Cancel".equalsIgnoreCase(messageType)) {
                return null;
            }

            List<List<Point>> polygons = new ArrayList<>();
            List<Circle> circles = new ArrayList<>();
            List<String> areas = new ArrayList<>();
            List<String> polygonUrls = new ArrayList<>();

            for (Element area : info == null
                    ? List.<Element>of()
                    : descendants(info, "area")) {

                String areaDescription = text(area, "areaDesc");

                if (!areaDescription.isBlank()
                        && !areas.contains(areaDescription)) {
                    areas.add(areaDescription);
                }

                for (Element polygon : children(area, "polygon")) {

                    List<Point> points = parsePoints(
                            polygon.getTextContent()
                    );

                    if (points.size() >= 3) {
                        polygons.add(points);
                    }
                }

                for (Element circle : children(area, "circle")) {

                    Circle parsed = parseCircle(
                            circle.getTextContent()
                    );

                    if (parsed != null) {
                        circles.add(parsed);
                    }
                }
            }

            if (info != null) {

                for (Element parameter : descendants(info, "parameter")) {

                    if ("polygon url".equalsIgnoreCase(
                            text(parameter, "valueName"))) {

                        String url = text(parameter, "value");

                        if (isSachetUrl(
                                url,
                                "/cap_public_website/FetchPolygonXMLFile")
                                && !polygonUrls.contains(url)) {

                            polygonUrls.add(url);
                        }
                    }
                }
            }

            for (String polygonUrl : polygonUrls) {

                try {

                    Document polygonDocument = parseXml(
                            fetchXml(polygonUrl)
                    );

                    for (Element polygon : descendants(
                            polygonDocument.getDocumentElement(),
                            "polygon")) {

                        List<Point> points = parsePoints(
                                polygon.getTextContent()
                        );

                        if (points.size() >= 3) {
                            polygons.add(points);
                        }
                    }

                } catch (IOException | ParserConfigurationException
                         | SAXException e) {

                    log.warn(
                            "Sachet CAP boundary unavailable for {}: {}",
                            capUrl,
                            e.getMessage()
                    );
                }
            }

            String headline = text(info, "headline");

            if (headline.isBlank()) {
                headline = feedTitle;
            }

            return new OfficialAlert(
                    text(root, "identifier"),
                    text(root, "status"),
                    text(root, "scope"),
                    messageType,
                    text(root, "references"),
                    text(root, "sender"),
                    text(info, "event"),
                    headline,
                    text(info, "description"),
                    text(info, "instruction"),
                    text(info, "severity"),
                    text(info, "urgency"),
                    areas,
                    parseTime(text(root, "sent")),
                    parseTime(text(info, "expires")),
                    capUrl,
                    polygons,
                    circles
            );

        } catch (IOException | InterruptedException
                 | ParserConfigurationException | SAXException
                 | DateTimeParseException e) {

            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            log.warn(
                    "Skipping Sachet CAP alert {}: {}",
                    capUrl,
                    e.getMessage()
            );

            return null;
        }
    }

    static AlertSelection selectActiveAlerts(
            List<OfficialAlert> retained,
            List<OfficialAlert> refreshed,
            Map<String, Instant> previousSuppressions,
            Instant now) {

        Map<String, Instant> suppressed = new HashMap<>();

        previousSuppressions.forEach((identifier, until) -> {

            if (until.isAfter(now)) {
                suppressed.put(identifier, until);
            }
        });

        for (OfficialAlert alert : refreshed) {

            if ("Cancel".equalsIgnoreCase(alert.messageType)
                    || "Update".equalsIgnoreCase(alert.messageType)) {

                referencedIdentifiers(alert.references).forEach(
                        identifier -> suppressed.put(
                                identifier,
                                now.plus(USER_ALERT_VISIBILITY)
                        )
                );
            }
        }

        Map<String, OfficialAlert> byIdentifier =
                new LinkedHashMap<>();

        for (OfficialAlert alert : retained) {

            if (isActive(alert, now)
                    && !suppressed.containsKey(alert.identifier)) {

                byIdentifier.put(alert.identifier, alert);
            }
        }

        for (OfficialAlert alert : refreshed) {

            if (isActive(alert, now)
                    && !suppressed.containsKey(alert.identifier)) {

                byIdentifier.put(alert.identifier, alert);
            }
        }

        List<OfficialAlert> alerts = byIdentifier.values()
                .stream()
                .sorted(
                        Comparator.comparing(
                                (OfficialAlert alert) -> alert.sentAt
                        ).reversed()
                )
                .toList();

        return new AlertSelection(
                alerts,
                Map.copyOf(suppressed)
        );
    }

    static List<OfficialAlert> selectUserVisibleAlerts(
            List<OfficialAlert> alerts,
            Instant now) {

        return alerts.stream()
                .filter(alert -> isUserVisible(alert, now))
                .toList();
    }

    private static boolean isActive(
            OfficialAlert alert,
            Instant now) {

        return "Actual".equalsIgnoreCase(alert.status)
                && "Public".equalsIgnoreCase(alert.scope)
                && !"Cancel".equalsIgnoreCase(alert.messageType)
                && !alert.identifier.isBlank()
                && alert.expiresAt != null
                && alert.expiresAt.isAfter(now);
    }

    private static boolean isUserVisible(
            OfficialAlert alert,
            Instant now) {

        return isActive(alert, now)
                && alert.sentAt != null
                && !alert.sentAt.plus(USER_ALERT_VISIBILITY)
                        .isBefore(now);
    }

    private boolean isStale(Instant now) {

        return refreshedAt == null
                || refreshedAt.isBefore(now.minus(STALE_AFTER));
    }

    static List<FeedEntry> parseFeedEntries(String content)
            throws ParserConfigurationException,
            IOException,
            SAXException {

        String trimmed = content.stripLeading();

        if (trimmed.regionMatches(true, 0, "<html", 0, 5)
                || trimmed.regionMatches(
                        true,
                        0,
                        "<!doctype html",
                        0,
                        14)) {

            return parseHtmlFeed(content);
        }

        Document rss = parseXml(content);

        return descendants(
                rss.getDocumentElement(),
                "item"
        ).stream()
                .map(item -> new FeedEntry(
                        text(item, "link"),
                        text(item, "title")
                ))
                .toList();
    }

    private static List<FeedEntry> parseHtmlFeed(String html)
            throws IOException {

        List<FeedEntry> entries = new ArrayList<>();

        new ParserDelegator().parse(
                new StringReader(html),
                new HTMLEditorKit.ParserCallback() {

                    private String link;
                    private StringBuilder title;

                    @Override
                    public void handleStartTag(
                            HTML.Tag tag,
                            MutableAttributeSet attributes,
                            int position) {

                        if (tag != HTML.Tag.A) {
                            return;
                        }

                        Object href = attributes.getAttribute(
                                HTML.Attribute.HREF
                        );

                        String candidate =
                                href == null ? "" : href.toString();

                        if (isSachetUrl(
                                candidate,
                                "/cap_public_website/FetchXMLFile")) {

                            link = candidate;
                            title = new StringBuilder();
                        }
                    }

                    @Override
                    public void handleText(
                            char[] data,
                            int position) {

                        if (title != null) {
                            title.append(data);
                        }
                    }

                    @Override
                    public void handleEndTag(
                            HTML.Tag tag,
                            int position) {

                        if (tag == HTML.Tag.A && link != null) {

                            entries.add(new FeedEntry(
                                    link,
                                    title.toString().trim()
                            ));

                            link = null;
                            title = null;
                        }
                    }
                },
                true
        );

        return entries;
    }

    record FeedEntry(String link, String title) {}

    private String fetchXml(String url)
            throws IOException, InterruptedException {

        if (!isSachetUrl(url, "/cap_public_website/")) {
            throw new IOException("Unexpected Sachet feed URL");
        }

        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header(
                        "Accept",
                        "application/rss+xml, application/xml, text/xml"
                )
                .GET()
                .build();

        HttpResponse<java.io.InputStream> response =
                client.send(
                        request,
                        HttpResponse.BodyHandlers.ofInputStream()
                );

        try (java.io.InputStream stream = response.body()) {

            if (response.statusCode() != 200) {
                throw new IOException(
                        "Sachet returned HTTP " + response.statusCode()
                );
            }

            byte[] content = stream.readNBytes(MAX_XML_BYTES + 1);

            if (content.length > MAX_XML_BYTES) {
                throw new IOException(
                        "Sachet XML document exceeds the 1 MB safety limit"
                );
            }

            return new String(
                    content,
                    java.nio.charset.StandardCharsets.UTF_8
            );
        }
    }

    private static boolean isSachetUrl(
            String value,
            String pathPrefix) {

        try {

            URI uri = URI.create(value);

            String path = uri.getPath();

            return "https".equalsIgnoreCase(uri.getScheme())
                    && "sachet.ndma.gov.in".equalsIgnoreCase(
                            uri.getHost())
                    && uri.getUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && path != null
                    && (pathPrefix.endsWith("/")
                            ? path.startsWith(pathPrefix)
                            : path.equals(pathPrefix));

        } catch (IllegalArgumentException e) {

            return false;
        }
    }

    private static Document parseXml(String xml)
            throws ParserConfigurationException,
            IOException,
            SAXException {

        DocumentBuilderFactory factory =
                DocumentBuilderFactory.newInstance();

        factory.setNamespaceAware(true);

        factory.setFeature(
                XMLConstants.FEATURE_SECURE_PROCESSING,
                true
        );

        factory.setFeature(
                "http://apache.org/xml/features/disallow-doctype-decl",
                true
        );

        factory.setFeature(
                "http://xml.org/sax/features/external-general-entities",
                false
        );

        factory.setFeature(
                "http://xml.org/sax/features/external-parameter-entities",
                false
        );

        factory.setAttribute(
                XMLConstants.ACCESS_EXTERNAL_DTD,
                ""
        );

        factory.setAttribute(
                XMLConstants.ACCESS_EXTERNAL_SCHEMA,
                ""
        );

        return factory.newDocumentBuilder().parse(
                new InputSource(new StringReader(xml))
        );
    }

    private static List<Element> descendants(
            Element parent,
            String localName) {

        List<Element> found = new ArrayList<>();

        NodeList nodes = parent.getElementsByTagNameNS(
                "*",
                localName
        );

        for (int i = 0; i < nodes.getLength(); i++) {

            if (nodes.item(i) instanceof Element element) {
                found.add(element);
            }
        }

        return found;
    }

    private static List<Element> children(
            Element parent,
            String localName) {

        List<Element> found = new ArrayList<>();

        for (Node child = parent.getFirstChild();
                child != null;
                child = child.getNextSibling()) {

            if (child instanceof Element element
                    && localName.equals(element.getLocalName())) {

                found.add(element);
            }
        }

        return found;
    }

    private static Element firstDescendant(
            Element parent,
            String localName) {

        List<Element> elements = descendants(parent, localName);

        return elements.isEmpty()
                ? null
                : elements.get(0);
    }

    private static String text(
            Element parent,
            String localName) {

        if (parent == null) {
            return "";
        }

        Element element = firstDescendant(
                parent,
                localName
        );

        return element == null
                ? ""
                : element.getTextContent().trim();
    }

    private static Instant parseTime(String value) {

        if (value.isBlank()) {
            return Instant.EPOCH;
        }

        try {

            return OffsetDateTime.parse(value).toInstant();

        } catch (DateTimeParseException e) {

            return ZonedDateTime.parse(
                    value,
                    DateTimeFormatter.RFC_1123_DATE_TIME
            ).toInstant();
        }
    }

    // Memory-safe polygon coordinate processing
    private static List<Point> parsePoints(String value) {

        List<Point> points = new ArrayList<>();

        if (value == null || value.isBlank()) {
            return points;
        }

        if (value.length() > 200_000) {

            log.warn(
                    "Skipping oversized Sachet polygon coordinate data"
            );

            return points;
        }

        String[] pairs = value.trim().split("\\s+");

        int limit = Math.min(
                pairs.length,
                MAX_POLYGON_POINTS
        );

        for (int i = 0; i < limit; i++) {

            String[] coordinates = pairs[i].split(",");

            if (coordinates.length != 2) {
                continue;
            }

            try {

                double lat = Double.parseDouble(coordinates[0]);
                double lon = Double.parseDouble(coordinates[1]);

                if (Double.isFinite(lat)
                        && Double.isFinite(lon)
                        && lat >= -90 && lat <= 90
                        && lon >= -180 && lon <= 180) {

                    points.add(new Point(lat, lon));
                }

            } catch (NumberFormatException ignored) {

                log.warn(
                        "Ignoring invalid coordinates in Sachet CAP polygon"
                );
            }
        }

        if (pairs.length > limit) {

            log.warn(
                    "Sachet polygon truncated to {} coordinate points",
                    limit
            );
        }

        return points;
    }

    private static Circle parseCircle(String value) {

        String[] parts = value.trim().split("\\s+");

        if (parts.length != 2) {
            return null;
        }

        try {

            String[] coordinates = parts[0].split(",");

            double lat = Double.parseDouble(coordinates[0]);
            double lon = Double.parseDouble(coordinates[1]);
            double radiusKm = Double.parseDouble(parts[1]);

            if (coordinates.length == 2
                    && Double.isFinite(lat)
                    && Double.isFinite(lon)
                    && Double.isFinite(radiusKm)
                    && lat >= -90 && lat <= 90
                    && lon >= -180 && lon <= 180
                    && radiusKm > 0) {

                return new Circle(lat, lon, radiusKm);
            }

        } catch (NumberFormatException
                 | ArrayIndexOutOfBoundsException ignored) {

            log.warn(
                    "Ignoring invalid coordinates in Sachet CAP circle"
            );
        }

        return null;
    }

    private static List<String> referencedIdentifiers(
            String references) {

        List<String> identifiers = new ArrayList<>();

        if (references == null || references.isBlank()) {
            return identifiers;
        }

        for (String reference : references.split("\\s+")) {

            String[] fields = reference.split(",");

            if (fields.length >= 2) {
                identifiers.add(fields[1]);
            }
        }

        return identifiers;
    }

    private static boolean contains(
            List<Point> polygon,
            double latitude,
            double longitude) {

        boolean inside = false;

        for (int i = 0, j = polygon.size() - 1;
                i < polygon.size();
                j = i++) {

            Point a = polygon.get(i);
            Point b = polygon.get(j);

            if ((a.latitude > latitude) != (b.latitude > latitude)
                    && longitude < (b.longitude - a.longitude)
                            * (latitude - a.latitude)
                            / (b.latitude - a.latitude)
                            + a.longitude) {

                inside = !inside;
            }
        }

        return inside;
    }

    private static double distanceKm(
            double lat1,
            double lon1,
            double lat2,
            double lon2) {

        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2)
                * Math.sin(dLon / 2);

        return EARTH_RADIUS_KM * 2
                * Math.atan2(
                        Math.sqrt(a),
                        Math.sqrt(1 - a)
                );
    }

    private record Point(double latitude, double longitude) {}

    private record Circle(
            double latitude,
            double longitude,
            double radiusKm) {}

    private record CapLoad(
            String url,
            OfficialAlert alert,
            boolean attempted) {}

    record AlertSelection(
            List<OfficialAlert> alerts,
            Map<String, Instant> suppressedIdentifiers) {}

    record OfficialAlert(
            String identifier,
            String status,
            String scope,
            String messageType,
            String references,
            String sender,
            String event,
            String headline,
            String description,
            String instruction,
            String severity,
            String urgency,
            List<String> areas,
            Instant sentAt,
            Instant expiresAt,
            String sourceUrl,
            List<List<Point>> polygons,
            List<Circle> circles) {

        boolean hasGeometry() {

            return !polygons.isEmpty()
                    || !circles.isEmpty();
        }

        boolean matches(
                double latitude,
                double longitude) {

            return polygons.stream().anyMatch(
                    polygon -> contains(
                            polygon,
                            latitude,
                            longitude
                    )
            ) || circles.stream().anyMatch(
                    circle -> distanceKm(
                            latitude,
                            longitude,
                            circle.latitude,
                            circle.longitude
                    ) <= circle.radiusKm
            );
        }

        boolean matchesPlace(String place) {

            if (place == null || place.isBlank()) {
                return false;
            }

            return areas.stream().anyMatch(
                    area -> containsPlace(area, place)
            ) || containsPlace(headline, place);
        }

        private static boolean containsPlace(
                String content,
                String place) {

            return Pattern.compile(
                    "(?iu)(?<![\\p{L}\\p{N}])"
                            + Pattern.quote(place.trim())
                            + "(?![\\p{L}\\p{N}])"
            ).matcher(content).find();
        }

        Map<String, Object> toMap(boolean approximate) {

            Map<String, Object> result = new LinkedHashMap<>();

            result.put("id", identifier);
            result.put("sender", sender);
            result.put("event", event);
            result.put("headline", headline);
            result.put("description", description);
            result.put("instruction", instruction);
            result.put("severity", severity);
            result.put("urgency", urgency);
            result.put("areas", areas);
            result.put("sent_at", sentAt.toString());
            result.put("expires_at", expiresAt.toString());
            result.put("source_url", sourceUrl);
            result.put("approximate_match", approximate);

            return result;
        }
    }
}
