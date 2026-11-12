package com.resq;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "simulation_scenarios")
public class SimulationScenario {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String name;
    public String scenarioType;
    @Column(length = 8000)
    public String configJson;
    @Column(length = 8000)
    public String baselineResultJson;
    @Column(length = 8000)
    public String alternativeResultJson;
    public Long createdBy;
    public Instant createdAt = Instant.now();
}
