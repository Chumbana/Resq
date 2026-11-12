package com.resq;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "provider_sync_status")
public class ProviderSyncStatus {
    @Id
    @Column(length = 40)
    public String source;

    @Column(name = "last_attempt_at")
    public Instant lastAttemptAt;

    @Column(name = "last_success_at")
    public Instant lastSuccessAt;

    @Column(name = "last_error", length = 1000)
    public String lastError;

    @Column(name = "records_updated")
    public Integer recordsUpdated;
}
