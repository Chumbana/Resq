package com.resq;

import jakarta.persistence.*;
import java.time.Instant;

/** Table: alerts (admin broadcasts) */
@Entity
@Table(name = "alerts")
public class Alert {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(length = 2000)
    public String message;
    public String targetArea;
    @Column(length = 2000)
    public String messageKn;
    public String language = "en";
    public String alertType = "official";
    public String priority = "normal";
    public Instant expiresAt;
    public Double targetLat;
    public Double targetLon;
    public Double targetRadiusKm;
    public Long createdBy;
    public Instant createdAt = Instant.now();
}
