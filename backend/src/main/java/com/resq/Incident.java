package com.resq;

import jakarta.persistence.*;
import java.time.Instant;

/** Table: incidents (an emergency report) */
@Entity
@Table(name = "incidents")
public class Incident {
    public static final double DEFAULT_POPULATION_DENSITY = 5000;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public Long reporterId;
    @Column(name = "kind")
    public String type;                        // flood, cyclone, ...
    public String area;
    @Column(length = 2000)
    public String description;
    public Double lat;
    public Double lon;
    @Column(name = "location_name", length = 255)
    public String locationName;
    public int peopleAffected;
    public String urgency;                     // Low / Medium / High
    public double hazardIntensity;             // 0-10
    public boolean roadBlocked;
    public double popDensity = DEFAULT_POPULATION_DENSITY;
    public String severity;                    // from the AI: Low / Medium / High / Critical
    public Double severityScore;               // 0-10
    public Double confidence;                  // 0-1
    @Column(length = 2000)
    public String needsJson = "{}";            // AI-predicted needs, stored as JSON text
    public String status = "open";             // open -> assigned -> in_progress -> resolved
    public String verificationStatus = "pending";
    public Long incidentGroupId;
    public String imagePath;
    public String source = "community";
    @Column(length = 4000)
    public String severityExplanationJson;
    @Column(length = 2000)
    public String duplicateHintsJson = "[]";
    public Instant createdAt = Instant.now();
}
