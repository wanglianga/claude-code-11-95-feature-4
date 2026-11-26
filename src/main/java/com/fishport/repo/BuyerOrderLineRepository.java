package com.fishport.repo;

import com.fishport.domain.BuyerOrderLine;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BuyerOrderLineRepository extends JpaRepository<BuyerOrderLine, Long> {
    List<BuyerOrderLine> findByOrderId(Long orderId);
}
