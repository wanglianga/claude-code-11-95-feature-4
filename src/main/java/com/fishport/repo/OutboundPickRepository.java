package com.fishport.repo;

import com.fishport.domain.OutboundPick;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OutboundPickRepository extends JpaRepository<OutboundPick, Long> {
    List<OutboundPick> findByOrderIdOrderByPickedAtAsc(Long orderId);
    List<OutboundPick> findByOrderIdAndCarNo(Long orderId, String carNo);
    List<OutboundPick> findByBatchId(Long batchId);
    List<OutboundPick> findByGateReleaseId(Long gateReleaseId);
    Optional<OutboundPick> findByPickNo(String pickNo);
}
