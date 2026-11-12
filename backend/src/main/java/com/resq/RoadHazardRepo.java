package com.resq;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoadHazardRepo extends JpaRepository<RoadHazard, Long> {
    List<RoadHazard> findByActiveTrue();
}
