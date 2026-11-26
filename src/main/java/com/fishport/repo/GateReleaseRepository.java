package com.fishport.repo;

import com.fishport.domain.GateRelease;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GateReleaseRepository extends JpaRepository<GateRelease, Long> {
    Optional<GateRelease> findByReleaseNo(String releaseNo);
    List<GateRelease> findByOrderIdAndCarNo(Long orderId, String carNo);
}
