package com.resq;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SimulationScenarioRepo extends JpaRepository<SimulationScenario, Long> {
    List<SimulationScenario> findAllByOrderByCreatedAtDesc();
}
