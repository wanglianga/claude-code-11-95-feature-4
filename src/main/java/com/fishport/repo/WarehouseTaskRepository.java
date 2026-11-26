package com.fishport.repo;

import com.fishport.domain.Types;
import com.fishport.domain.WarehouseTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WarehouseTaskRepository extends JpaRepository<WarehouseTask, Long> {
    Optional<WarehouseTask> findByTaskNo(String taskNo);
    List<WarehouseTask> findByStatus(Types.TaskStatus status);
    List<WarehouseTask> findByBatchId(Long batchId);
}
