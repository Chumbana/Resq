package com.resq;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IncidentRepo extends JpaRepository<Incident, Long> {
    List<Incident> findByReporterIdOrderByCreatedAtDesc(Long reporterId);
    List<Incident> findAllByOrderBySeverityScoreDesc();
    List<Incident> findByStatusOrderBySeverityScoreDesc(String status);
    long countByStatusIn(Collection<String> statuses);
    long countBySeverityAndStatusIn(String severity, Collection<String> statuses);
    long countByReporterIdAndStatusIn(Long reporterId, Collection<String> statuses);
    List<Incident> findByIncidentGroupId(Long incidentGroupId);
}
