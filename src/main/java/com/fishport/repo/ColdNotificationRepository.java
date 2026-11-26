package com.fishport.repo;

import com.fishport.domain.ColdNotification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ColdNotificationRepository extends JpaRepository<ColdNotification, Long> {
    List<ColdNotification> findByBatchIdOrderByCreatedAtAsc(Long batchId);
    List<ColdNotification> findByOrderIdOrderByCreatedAtAsc(Long orderId);
    List<ColdNotification> findAllByOrderByCreatedAtAsc();
}
