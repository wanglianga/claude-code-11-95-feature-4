package com.fishport.repo;

import com.fishport.domain.LocationMove;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LocationMoveRepository extends JpaRepository<LocationMove, Long> {
    List<LocationMove> findByBatchIdOrderByMovedAtAsc(Long batchId);
    List<LocationMove> findByBoxIdOrderByMovedAtAsc(Long boxId);
}
