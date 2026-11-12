package com.resq;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
    name = "alert_region_subscriptions",
    uniqueConstraints = @UniqueConstraint(
        columnNames = {"user_id", "region_label"}
    )
)
public class RegionSubscription {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "user_id", nullable = false)
    public Long userId;

    @Column(name = "region_label", nullable = false, length = 120)
    public String regionLabel;

    @Column(nullable = false)
    public double latitude;

    @Column(nullable = false)
    public double longitude;

    @Column(name = "location_name", length = 255)
    public String locationName;

    @Column(name = "radius_km", nullable = false)
    public double radiusKm;

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt = Instant.now();
}