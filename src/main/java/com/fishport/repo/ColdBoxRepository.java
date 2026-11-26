package com.fishport.repo;

import com.fishport.domain.ColdBox;
import com.fishport.domain.Types;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ColdBoxRepository extends JpaRepository<ColdBox, Long> {
    Optional<ColdBox> findByBoxNo(String boxNo);
    List<ColdBox> findByBatchId(Long batchId);
    List<ColdBox> findByLocationId(Long locationId);
    List<ColdBox> findByStatus(Types.BoxStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ColdBox b where b.id = :id")
    Optional<ColdBox> lockById(@Param("id") Long id);
}
