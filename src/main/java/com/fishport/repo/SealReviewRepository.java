package com.fishport.repo;

import com.fishport.domain.SealReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SealReviewRepository extends JpaRepository<SealReview, Long> {
    Optional<SealReview> findByBatchId(Long batchId);
}
