package com.resq;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Table: disaster_events (live + historical events from NASA EONET and NASA FIRMS) */
@Entity
@Table(name = "disaster_events",
       uniqueConstraints = @UniqueConstraint(columnNames = {"source", "external_id"}))
public class DisasterEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "source")
    public String source;          // EONET | FIRMS
    @Column(name = "external_id")
    public String externalId;
    @Column(length = 500)
    public String title;
    public String category;        // floods, wildfires, severeStorms, ...
    public Double lat;
    public Double lon;
    @Column(name = "location_name", length = 255)
    public String locationName;
    public Instant eventTime;
    public String status;          // open | closed
    public Double magnitude;       // FIRMS: fire radiative power, EONET: magnitudeValue if present
    @Column(length = 500)
    public String url;
    @Column(name = "official_alert_level", length = 32)
    public String officialAlertLevel;
    @Column(name = "official_alert_score")
    public Double officialAlertScore;
    @Column(name = "description", columnDefinition = "TEXT")
    public String description;
    @Column(name = "impact_summary", columnDefinition = "TEXT")
    public String impactSummary;
    @Column(name = "affected_area", columnDefinition = "TEXT")
    public String affectedArea;
    @Column(name = "image_url", length = 1000)
    public String imageUrl;
    @Column(name = "source_updated_at")
    public Instant sourceUpdatedAt;
    public Instant fetchedAt = Instant.now();
}