package com.fishport.repo;

import com.fishport.domain.OrderReturn;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderReturnRepository extends JpaRepository<OrderReturn, Long> {
    List<OrderReturn> findByOrderIdOrderByReturnedAtAsc(Long orderId);
}
