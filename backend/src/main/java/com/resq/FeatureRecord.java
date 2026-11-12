package com.resq;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(name = "resq_feature_records", indexes = {
    @Index(name = "idx_feature_kind_created", columnList = "kind,created_at"),
    @Index(name = "idx_feature_kind_owner", columnList = "kind,owner_id")
})
public class FeatureRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(nullable = false, length = 40)
    public String kind;

    @Column(name = "owner_id")
    public Long ownerId;

    @Column(name = "target_id")
    public Long targetId;

    @Column(name = "incident_id")
    public Long incidentId;

    @Column(name = "region_label", length = 160)
    public String regionLabel;

    public Double latitude;
    public Double longitude;

    @Column(name = "location_name", length = 255)
    public String locationName;

    @Column(name = "radius_km")
    public Double radiusKm;

    @Column(nullable = false, length = 40)
    public String status = "active";

    @Column(name = "source_url", length = 1000)
    public String sourceUrl;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    public String payloadJson = "{}";

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt = Instant.now();
}