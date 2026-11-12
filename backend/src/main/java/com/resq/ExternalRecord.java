package com.resq;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Raw, deduplicated observations from external weather and disaster services. */
@Entity
@Table(name = "external_records", uniqueConstraints = @UniqueConstraint(columnNames = {"source", "external_id"}))
public class ExternalRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(nullable = false, length = 40)
    public String source;
    @Column(name = "external_id", nullable = false, length = 300)
    public String externalId;
    @Column(name = "record_type", nullable = false, length = 50)
    public String recordType;
    @Column(length = 500)
    public String title;
    @Column(length = 500)
    public String area;
    public Double latitude;
    public Double longitude;
    @Column(name = "location_name", length = 255)
    public String locationName;
    @Column(name = "observed_at", length = 80)
    public String observedAt;
    @Column(name = "payload_json", columnDefinition = "TEXT")
    public String payloadJson;
    public Instant fetchedAt = Instant.now();
}
