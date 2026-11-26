package com.fishport.repo;

import com.fishport.domain.BuyerOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BuyerOrderRepository extends JpaRepository<BuyerOrder, Long> {
    Optional<BuyerOrder> findByOrderNo(String orderNo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from BuyerOrder o where o.orderNo = :no")
    Optional<BuyerOrder> lockByOrderNo(@Param("no") String orderNo);
}
