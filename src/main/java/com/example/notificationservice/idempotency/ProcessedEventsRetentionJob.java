package com.example.notificationservice.idempotency;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class ProcessedEventsRetentionJob {

    private final ProcessedEventStore processedEventStore;

    @Value("${app.processed-events.retention-days:30}")
    private int retentionDays;

    @Scheduled(cron = "${app.processed-events.cleanup-cron:0 30 3 * * *}")
    public void purgeOldMarkers() {
        try {
            int deleted = processedEventStore.deleteOlderThanDays(retentionDays);
            log.info("Processed-events retention cleanup done (deleted={}, retentionDays={})", deleted, retentionDays);
        } catch (Exception e) {
            log.error("Processed-events retention cleanup failed (errorType={})", e.getClass().getSimpleName());
        }
    }
}
