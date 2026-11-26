package com.fishport.repo;

import com.fishport.domain.Payment;
import com.fishport.domain.Types;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByOrderIdOrderByPaidAtAsc(Long orderId);
    List<Payment> findByOrderIdAndEntryType(Long orderId, Types.PaymentType type);
}
