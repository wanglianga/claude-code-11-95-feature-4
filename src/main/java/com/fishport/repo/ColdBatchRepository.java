package com.fishport.repo;

import com.fishport.domain.ColdBatch;
import com.fishport.domain.Types;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ColdBatchRepository extends JpaRepository<ColdBatch, Long> {
    Optional<ColdBatch> findByBatchNo(String batchNo);
    List<ColdBatch> findByStatus(Types.BatchStatus status);
    List<ColdBatch> findByZoneAndSpeciesCodeAndStatus(Types.Zone zone, String speciesCode, Types.BatchStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ColdBatch b where b.batchNo = :no")
    Optional<ColdBatch> lockByBatchNo(@Param("no") String batchNo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ColdBatch b where b.id = :id")
    Optional<ColdBatch> lockById(@Param("id") Long id);
}
