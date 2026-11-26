package com.fishport.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 封签复核：复核期内批次箱不可被共享库位策略拣出；required=false 时入库即通过 */
@Entity
@Table(name = "seal_reviews")
public class SealReview {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "batch_id", nullable = false, unique = true)
    private Long batchId;
    @Column(nullable = false)
    private Boolean required;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.SealStatus status = Types.SealStatus.PENDING;
    @Column(name = "requested_at", nullable = false)
    private LocalDateTime requestedAt;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    private String reviewer;
    private String remark;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public Boolean getRequired() { return required; }
    public void setRequired(Boolean required) { this.required = required; }
    public Types.SealStatus getStatus() { return status; }
    public void setStatus(Types.SealStatus status) { this.status = status; }
    public LocalDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public String getReviewer() { return reviewer; }
    public void setReviewer(String reviewer) { this.reviewer = reviewer; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
}
