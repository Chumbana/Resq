package com.resq;

import org.springframework.data.jpa.repository.JpaRepository;

public interface HistoricalRepo extends JpaRepository<HistoricalEvent, Long> {
}
