package com.resq;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExternalRecordRepo extends JpaRepository<ExternalRecord, Long> {
    Optional<ExternalRecord> findBySourceAndExternalId(String source, String externalId);
    List<ExternalRecord> findTop500ByRecordTypeOrderByFetchedAtDesc(String recordType);
    List<ExternalRecord> findTop500BySourceOrderByFetchedAtDesc(String source);
}
