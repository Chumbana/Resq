package com.resq;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Audit trail for duplicate checks and admin verification actions. */
@Entity
@Table(name = "report_verification_records")
public class ReportVerification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public Long reportId;
    public Long matchedReportId;
    public String action;
    public double similarityScore;
    @Column(length = 4000)
    public String reasonsJson = "[]";
    public String performedByRole;
    public Long performedByUserId;
    public Instant createdAt = Instant.now();
}
