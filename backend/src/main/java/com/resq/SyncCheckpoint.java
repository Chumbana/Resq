package com.resq;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Persistent cursor for resumable multi-year external-data imports. */
@Entity
@Table(name = "sync_checkpoints")
public class SyncCheckpoint {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(nullable = false, unique = true, length = 60)
    public String source;
    @Column(name = "next_date", nullable = false)
    public LocalDate nextDate;
    @Column(name = "end_date", nullable = false)
    public LocalDate endDate;
    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt = Instant.now();
}
