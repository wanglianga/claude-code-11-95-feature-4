package com.fishport.repo;

import com.fishport.domain.ColdLocation;
import com.fishport.domain.Types;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ColdLocationRepository extends JpaRepository<ColdLocation, Long> {
    Optional<ColdLocation> findByLocationNo(String locationNo);
    List<ColdLocation> findByZoneAndActiveTrue(Types.Zone zone);
    List<ColdLocation> findByActiveTrue();

    /** 入库/转仓容量决策时锁住候选库位，串行化同一格的占用计算 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from ColdLocation l where l.id in :ids")
    List<ColdLocation> lockByIds(@Param("ids") List<Long> ids);
}
