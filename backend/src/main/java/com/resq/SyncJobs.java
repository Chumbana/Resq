package com.resq;

import java.time.LocalDate;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Pulls fresh data on a timer. One failing API never stops the others. */
@Component
public class SyncJobs {
    private final NasaService nasa;
    private final GdacsService gdacs;
    private final UserRepo users;
    private final ProviderSyncStatusRepo syncStatuses;
    private final boolean enabled;
    private Instant lastManualSyncAt;

    public SyncJobs(NasaService nasa, GdacsService gdacs, UserRepo users, ProviderSyncStatusRepo syncStatuses,
                    @Value("${resq.sync.enabled:true}") boolean enabled) {
        this.nasa = nasa;
        this.gdacs = gdacs;
        this.users = users;
        this.syncStatuses = syncStatuses;
        this.enabled = enabled;
    }

    @Scheduled(initialDelay = 20_000, fixedDelayString = "${resq.sync.live-delay-ms:900000}")
    public void hourly() { if (enabled) syncLive(); }

    @Scheduled(initialDelay = 60_000, fixedDelay = 86_400_000)     // every day
    public void daily() { if (enabled) syncHistory(365); }

    public synchronized Map<String, Object> syncLive() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("gdacs_updated", runTracked("GDACS", gdacs::syncRecent));
        r.put("eonet_updated", runTracked("EONET", () -> nasa.syncEonet("open", 30)));
        r.put("firms_updated", runTracked("FIRMS", () -> nasa.syncFirms(2)));
        return r;
    }

    public synchronized Map<String, Object> manualSync() {
        Instant now = Instant.now();
        if (lastManualSyncAt != null && now.isBefore(lastManualSyncAt.plus(Duration.ofMinutes(1)))) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "A manual disaster feed refresh was recently requested. Please wait one minute.");
        }
        lastManualSyncAt = now;
        return syncLive();
    }

    public Map<String, Object> syncHistory(int days) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("eonet_closed_new", run(() -> nasa.syncEonet("closed", Math.min(days, 365))));
        LocalDate to = LocalDate.now().minusDays(3);                                  // POWER lags a few days
        for (User n : users.findByRole("ngo")) {
            if (n.lat == null || n.lon == null) continue;
            r.put("power:" + n.lat + "," + n.lon, run(() -> nasa.syncPower(n.lat, n.lon, to.minusDays(days), to)));
        }
        return r;
    }

    private interface Job { Object call() throws Exception; }

    private Object run(Job j) {
        try { return j.call(); } catch (Exception e) {
            System.out.println("Sync problem: " + e.getMessage());
            return "failed: " + e.getMessage();
        }
    }

    private Object runTracked(String source, Job job) {
        ProviderSyncStatus status = syncStatuses.findById(source).orElseGet(ProviderSyncStatus::new);
        status.source = source;
        status.lastAttemptAt = Instant.now();
        try {
            Object result = job.call();
            status.lastSuccessAt = Instant.now();
            status.lastError = null;
            status.recordsUpdated = result instanceof Number number ? number.intValue() : null;
            syncStatuses.save(status);
            return result;
        } catch (Exception error) {
            status.lastError = "Provider sync failed (" + error.getClass().getSimpleName() + ")";
            syncStatuses.save(status);
            System.err.println(source + " sync failed: " + error.getClass().getSimpleName());
            return "failed: " + status.lastError;
        }
    }
}