package com.resq;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "shelters")
public class Shelter {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String name;
    public String facilityType;
    public double lat;
    public double lon;
    @Column(name = "location_name", length = 255)
    public String locationName;
    public int capacity;
    public int occupancy;
    public String facilities;
    public String accessibility;
    public String source;
    public Instant verifiedAt = Instant.now();
}
