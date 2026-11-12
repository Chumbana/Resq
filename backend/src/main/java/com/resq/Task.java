package com.resq;

import jakarta.persistence.*;
import java.time.Instant;

/** Table: tasks (work given to an NGO for an incident) */
@Entity
@Table(name = "tasks")
public class Task {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public Long incidentId;
    public Long ngoId;
    @Column(length = 2000)
    public String planJson = "{}";
    public double distanceKm;
    public double etaHours;
    public String status = "assigned";   // assigned / accepted / declined / en_route / completed
    @Column(length = 4000)
    public String explanationJson;
    public Instant createdAt = Instant.now();
}
