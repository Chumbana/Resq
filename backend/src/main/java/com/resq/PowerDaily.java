package com.resq;

import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** Table: power_daily (NASA POWER daily history for one point) */
@Entity
@Table(name = "power_daily",
       uniqueConstraints = @UniqueConstraint(columnNames = {"lat", "lon", "obs_date"}))
public class PowerDaily {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public double lat;
    public double lon;
    @Column(name = "location_name", length = 255)
    public String locationName;
    @Column(name = "obs_date")
    public LocalDate obsDate;
    public Double rainMm;          // PRECTOTCORR
    public Double tempC;           // T2M
    public Double humidity;        // RH2M
    public Double windMs;          // WS10M
}