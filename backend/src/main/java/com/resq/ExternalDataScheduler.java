
package com.resq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodic refreshes.
 * Manual refresh is also available to admins at POST /api/external/sync.
 */
@Component
public class ExternalDataScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(ExternalDataScheduler.class);

    private final ExternalDataService external;

    public ExternalDataScheduler(ExternalDataService external) {
        this.external = external;
    }

    // Refresh live external disaster data every 6 hours.
    @Scheduled(
            fixedDelayString = "${resq.ingest.live-delay-ms:21600000}",
            initialDelayString = "${resq.ingest.initial-delay-ms:30000}"
    )
    public void refreshLive() {

        try {
            log.info(
                    "External live data refreshed: {}",
                    external.syncLive()
            );

        } catch (Exception e) {
            log.warn(
                    "External live data refresh failed: {}",
                    e.getMessage()
            );
        }
    }

    // Refresh historical NASA POWER data every 7 days.
    @Scheduled(
            fixedDelayString = "${resq.ingest.history-delay-ms:604800000}",
            initialDelayString = "${resq.ingest.history-initial-delay-ms:120000}"
    )
    public void refreshHistory() {

        try {
            log.info(
                    "NASA POWER history added: {}",
                    external.syncPower()
            );

        } catch (Exception e) {
            log.warn(
                    "NASA POWER refresh failed: {}",
                    e.getMessage()
            );
        }
    }

    // Process smaller backfill operations every 10 minutes.
    @Scheduled(
            fixedDelayString = "${resq.ingest.backfill-delay-ms:600000}",
            initialDelayString = "${resq.ingest.backfill-initial-delay-ms:45000}"
    )
    public void processBackfill() {

        try {
            log.info(
                    "Historical import progress: {}",
                    external.processBackfillChunk()
            );

        } catch (Exception e) {
            log.warn(
                    "Historical import chunk failed and will retry: {}",
                    e.getMessage()
            );
        }
    }
}
