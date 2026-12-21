package com.resq;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.ParserConfigurationException;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;

class SachetAlertServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");

    @Test
    void parsesCapLinksFromTheHtmlFeedListing()
            throws ParserConfigurationException, IOException, SAXException {
        String html = """
                <html><head><META http-equiv="Content-Type" content="text/html; charset=UTF-8">
                </head><body><dl><dd>
                <a href="https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=123">Dense Fog &amp; Low Visibility</a>
                </dd><dt><span class="comments">Mon, 21 Dec 2026 10:27:16 GMT</span></dt>
                <dd><a href="https://example.com/cap.xml">Ignore external link</a></dd>
                </dl></body></html>
                """;

        assertEquals(
                List.of(new SachetAlertService.FeedEntry(
                        "https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=123",
                        "Dense Fog & Low Visibility")),
                SachetAlertService.parseFeedEntries(html));
    }

    @Test
    void continuesToParseRssFeedItems()
            throws ParserConfigurationException, IOException, SAXException {
        String rss = """
                <rss><channel><item>
                <title>Dense Fog</title>
                <link>https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=123</link>
                </item></channel></rss>
                """;

        assertEquals(
                List.of(new SachetAlertService.FeedEntry(
                        "https://sachet.ndma.gov.in/cap_public_website/FetchXMLFile?identifier=123",
                        "Dense Fog")),
                SachetAlertService.parseFeedEntries(rss));
    }

    @Test
    void globalSelectionKeepsActiveAlertsOlderThanTwentyFourHours() {
        var recent = alert("recent", "Alert", "", NOW.minusSeconds(23 * 60 * 60), NOW.plusSeconds(60));
        var oldButUnexpired = alert("old", "Alert", "", NOW.minusSeconds(24 * 60 * 60 + 1), NOW.plusSeconds(60));

        var result = SachetAlertService.selectActiveAlerts(
                List.of(recent, oldButUnexpired), List.of(), Map.of(), NOW);

        assertEquals(
                List.of("recent", "old"),
                result.alerts().stream().map(SachetAlertService.OfficialAlert::identifier).toList());
    }

    @Test
    void userVisibilityStillExcludesAlertsSentMoreThanTwentyFourHoursAgo() {
        var recent = alert("recent", "Alert", "", NOW.minusSeconds(23 * 60 * 60), NOW.plusSeconds(60));
        var oldButUnexpired = alert("old", "Alert", "", NOW.minusSeconds(24 * 60 * 60 + 1), NOW.plusSeconds(60));

        var result = SachetAlertService.selectUserVisibleAlerts(List.of(recent, oldButUnexpired), NOW);

        assertEquals(List.of("recent"), result.stream().map(SachetAlertService.OfficialAlert::identifier).toList());
    }

    @Test
    void honorsEarlierOfficialExpiryEvenWithinTwentyFourHours() {
        var officiallyExpired = alert("expired", "Alert", "", NOW.minusSeconds(60), NOW.minusSeconds(1));

        var result = SachetAlertService.selectActiveAlerts(
                List.of(officiallyExpired), List.of(officiallyExpired), Map.of(), NOW);

        assertEquals(List.of(), result.alerts());
    }

    @Test
    void retainsVisibleAlertsWhenTheyDisappearFromTheFeed() {
        var recentlyFetched = alert("retained", "Alert", "", NOW.minusSeconds(60), NOW.plusSeconds(60));

        var result = SachetAlertService.selectActiveAlerts(
                List.of(recentlyFetched), List.of(), Map.of(), NOW);

        assertEquals(List.of(recentlyFetched), result.alerts());
    }

    @Test
    void cancellationSuppressesPreviouslyFetchedAlertAcrossRefreshes() {
        var original = alert("original", "Alert", "", NOW.minusSeconds(60), NOW.plusSeconds(60));
        var cancellation = alert("cancel", "Cancel", "ndma,original,2026-11-10T11:00:00Z",
                NOW.minusSeconds(30), NOW.plusSeconds(60));

        var cancelled = SachetAlertService.selectActiveAlerts(
                List.of(original), List.of(cancellation), Map.of(), NOW);
        var nextRefresh = SachetAlertService.selectActiveAlerts(
                List.of(), List.of(original), cancelled.suppressedIdentifiers(), NOW.plusSeconds(60));

        assertEquals(List.of(), cancelled.alerts());
        assertEquals(List.of(), nextRefresh.alerts());
    }

    @Test
    void updateReplacesReferencedAlertAndKeepsTheReplacementOnLaterRefreshes() {
        var original = alert("original", "Alert", "", NOW.minusSeconds(60), NOW.plusSeconds(60));
        var update = alert("update", "Update", "ndma,original,2026-11-10T11:00:00Z",
                NOW.minusSeconds(30), NOW.plusSeconds(60));

        var updated = SachetAlertService.selectActiveAlerts(
                List.of(original), List.of(update), Map.of(), NOW);
        var nextRefresh = SachetAlertService.selectActiveAlerts(
                updated.alerts(), List.of(), updated.suppressedIdentifiers(), NOW.plusSeconds(30));

        assertEquals(List.of(update), updated.alerts());
        assertEquals(List.of(update), nextRefresh.alerts());
    }

    private static SachetAlertService.OfficialAlert alert(
            String identifier, String messageType, String references, Instant sentAt, Instant expiresAt) {
        return new SachetAlertService.OfficialAlert(
                identifier, "Actual", "Public", messageType, references,
                "NDMA", "Flood", "Flood warning", "", "", "Moderate", "Immediate",
                List.of("Test area"), sentAt, expiresAt, "https://sachet.ndma.gov.in/alert",
                List.of(), List.of());
    }
}
