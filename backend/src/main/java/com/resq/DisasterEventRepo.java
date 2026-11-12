package com.resq;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DisasterEventRepo extends JpaRepository<DisasterEvent, Long> {
    Optional<DisasterEvent> findBySourceAndExternalId(String source, String externalId);
    List<DisasterEvent> findBySourceAndEventTimeAfter(String source, Instant after);
    List<DisasterEvent> findByEventTimeAfterOrderByEventTimeDesc(Instant after);
    List<DisasterEvent> findBySourceAndEventTimeAfterOrderByEventTimeDesc(String source, Instant after);
}