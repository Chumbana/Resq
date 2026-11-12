package com.resq;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "road_hazards")
public class RoadHazard {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String hazardType;
    public String description;
    public double lat;
    public double lon;
    @Column(name = "location_name", length = 255)
    public String locationName;
    public double radiusKm = 0.5;
    public boolean active = true;
    public String source = "community_report";
    public Long reportedBy;
    public Instant updatedAt = Instant.now();
    @Column(length = 2000)
    public String notes;
}
