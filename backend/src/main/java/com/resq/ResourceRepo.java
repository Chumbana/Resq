package com.resq;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResourceRepo extends JpaRepository<Resource, Long> {
    List<Resource> findByNgoId(Long ngoId);
    Optional<Resource> findByNgoIdAndName(Long ngoId, String name);
}
