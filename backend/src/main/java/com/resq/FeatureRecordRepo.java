package com.resq;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeatureRecordRepo extends JpaRepository<FeatureRecord, Long> {
    List<FeatureRecord> findByKindOrderByCreatedAtDesc(String kind);

    List<FeatureRecord> findByKindAndOwnerIdOrderByCreatedAtDesc(
        String kind, Long ownerId
    );

    List<FeatureRecord> findByKindAndTargetIdOrderByCreatedAtDesc(
        String kind, Long targetId
    );

    Optional<FeatureRecord> findByIdAndKind(Long id, String kind);

    List<FeatureRecord> findByKindAndIncidentIdOrderByCreatedAtDesc(
        String kind, Long incidentId
    );
}