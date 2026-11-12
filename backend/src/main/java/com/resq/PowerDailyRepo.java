package com.resq;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PowerDailyRepo extends JpaRepository<PowerDaily, Long> {
    List<PowerDaily> findByLatAndLonAndObsDateGreaterThanEqualOrderByObsDate(double lat, double lon, LocalDate from);
    long countByLatAndLon(double lat, double lon);
}