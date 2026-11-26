package com.fishport.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 仓内任务：停电转仓 / 温度超限退检；带冷链时限，逾期完成标记 cold_chain_breached */
@Entity
@Table(name = "warehouse_tasks")
public class WarehouseTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "task_no", nullable = false, unique = true)
    private String taskNo;
    @Column(name = "task_type", nullable = false)
    @Enumerated(EnumType.STRING)
    private Types.TaskType taskType;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.TaskStatus status = Types.TaskStatus.OPEN;
    @Column(nullable = false)
    private String reason;
    @Column(name = "batch_id")
    private Long batchId;
    @Column(name = "from_location_id")
    private Long fromLocationId;
    @Column(name = "to_location_id")
    private Long toLocationId;
    @Column(name = "deadline_at")
    private LocalDateTime deadlineAt;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;
    @Column(name = "cold_chain_breached", nullable = false)
    private Boolean coldChainBreached = false;
    private String detail;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTaskNo() { return taskNo; }
    public void setTaskNo(String taskNo) { this.taskNo = taskNo; }
    public Types.TaskType getTaskType() { return taskType; }
    public void setTaskType(Types.TaskType taskType) { this.taskType = taskType; }
    public Types.TaskStatus getStatus() { return status; }
    public void setStatus(Types.TaskStatus status) { this.status = status; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public Long getFromLocationId() { return fromLocationId; }
    public void setFromLocationId(Long fromLocationId) { this.fromLocationId = fromLocationId; }
    public Long getToLocationId() { return toLocationId; }
    public void setToLocationId(Long toLocationId) { this.toLocationId = toLocationId; }
    public LocalDateTime getDeadlineAt() { return deadlineAt; }
    public void setDeadlineAt(LocalDateTime deadlineAt) { this.deadlineAt = deadlineAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public Boolean getColdChainBreached() { return coldChainBreached; }
    public void setColdChainBreached(Boolean coldChainBreached) { this.coldChainBreached = coldChainBreached; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
