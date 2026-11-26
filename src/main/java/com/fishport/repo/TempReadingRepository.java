package com.fishport.repo;

import com.fishport.domain.TempReading;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TempReadingRepository extends JpaRepository<TempReading, Long> {
    List<TempReading> findByBatchIdOrderByOccurredAtAsc(Long batchId);
}
