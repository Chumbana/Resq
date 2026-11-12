package com.resq;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskRepo extends JpaRepository<Task, Long> {
    List<Task> findByNgoIdOrderByCreatedAtDesc(Long ngoId);
    List<Task> findAllByOrderByCreatedAtDesc();
    List<Task> findByIncidentId(Long incidentId);
    long countByNgoIdAndStatus(Long ngoId, String status);
    long countByNgoIdAndStatusIn(Long ngoId, Collection<String> statuses);
}
