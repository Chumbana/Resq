package com.resq;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRepo extends JpaRepository<Alert, Long> {
    List<Alert> findTop10ByOrderByCreatedAtDesc();
}
