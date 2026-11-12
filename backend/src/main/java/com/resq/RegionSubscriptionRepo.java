package com.resq;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RegionSubscriptionRepo
        extends JpaRepository<RegionSubscription, Long> {
    List<RegionSubscription> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<RegionSubscription> findByIdAndUserId(Long id, Long userId);

    boolean existsByUserIdAndRegionLabelIgnoreCase(
        Long userId, String regionLabel
    );
}