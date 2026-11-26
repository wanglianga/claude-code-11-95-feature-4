package com.fishport.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 库位移动单（只追加）：入库、转仓、拒收进待检区、退货回库均留痕，原提货记录不被改写 */
@Entity
@Table(name = "location_moves")
public class LocationMove {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "box_id", nullable = false)
    private Long boxId;
    @Column(name = "batch_id", nullable = false)
    private Long batchId;
    @Column(name = "from_location_id")
    private Long fromLocationId;
    @Column(name = "to_location_id", nullable = false)
    private Long toLocationId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.MoveReason reason;
    @Column(name = "task_id")
    private Long taskId;
    @Column(name = "moved_at", nullable = false)
    private LocalDateTime movedAt;
    private String actor;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBoxId() { return boxId; }
    public void setBoxId(Long boxId) { this.boxId = boxId; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public Long getFromLocationId() { return fromLocationId; }
    public void setFromLocationId(Long fromLocationId) { this.fromLocationId = fromLocationId; }
    public Long getToLocationId() { return toLocationId; }
    public void setToLocationId(Long toLocationId) { this.toLocationId = toLocationId; }
    public Types.MoveReason getReason() { return reason; }
    public void setReason(Types.MoveReason reason) { this.reason = reason; }
    public Long getTaskId() { return taskId; }
    public void setTaskId(Long taskId) { this.taskId = taskId; }
    public LocalDateTime getMovedAt() { return movedAt; }
    public void setMovedAt(LocalDateTime movedAt) { this.movedAt = movedAt; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
