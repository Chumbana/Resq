package com.resq;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportVerificationRepo extends JpaRepository<ReportVerification, Long> {
    List<ReportVerification> findByReportIdOrderByCreatedAtDesc(Long reportId);
}
