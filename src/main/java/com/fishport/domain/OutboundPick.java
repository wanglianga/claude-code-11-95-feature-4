package com.fishport.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 逐箱拣货记录（只追加）：分两车提货逐车扣箱；拒收/退货只新增记录，不改写原行 */
@Entity
@Table(name = "outbound_picks")
public class OutboundPick {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "pick_no", nullable = false, unique = true)
    private String pickNo;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Column(name = "line_id", nullable = false)
    private Long lineId;
    @Column(name = "box_id", nullable = false)
    private Long boxId;
    @Column(name = "batch_id", nullable = false)
    private Long batchId;
    @Column(name = "car_no", nullable = false)
    private String carNo;
    @Column(name = "gate_release_id")
    private Long gateReleaseId;
    @Column(name = "picked_at", nullable = false)
    private LocalDateTime pickedAt;
    private String actor;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPickNo() { return pickNo; }
    public void setPickNo(String pickNo) { this.pickNo = pickNo; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getLineId() { return lineId; }
    public void setLineId(Long lineId) { this.lineId = lineId; }
    public Long getBoxId() { return boxId; }
    public void setBoxId(Long boxId) { this.boxId = boxId; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public String getCarNo() { return carNo; }
    public void setCarNo(String carNo) { this.carNo = carNo; }
    public Long getGateReleaseId() { return gateReleaseId; }
    public void setGateReleaseId(Long gateReleaseId) { this.gateReleaseId = gateReleaseId; }
    public LocalDateTime getPickedAt() { return pickedAt; }
    public void setPickedAt(LocalDateTime pickedAt) { this.pickedAt = pickedAt; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
