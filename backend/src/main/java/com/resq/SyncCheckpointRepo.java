package com.resq;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SyncCheckpointRepo extends JpaRepository<SyncCheckpoint, Long> {
    Optional<SyncCheckpoint> findBySource(String source);
}
