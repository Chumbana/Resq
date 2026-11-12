package com.resq;

import jakarta.persistence.*;

/** Table: historical_events (past disasters, used by Insights) */
@Entity
@Table(name = "historical_events")
public class HistoricalEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(name = "event_year")
    public int year;
    @Column(name = "kind")
    public String type;
    public String region;
    public int deaths;
    public int injuries;
    public double lossMusd;     // million USD
    public double areaKm2;
}
