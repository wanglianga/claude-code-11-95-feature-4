package com.fishport.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 箱码：逐箱挂来源批次与当前库位；共库拣货必须逐箱核对航次/批次，冻结状态不跨批次套用 */
@Entity
@Table(name = "cold_boxes")
public class ColdBox {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "box_no", nullable = false, unique = true)
    private String boxNo;
    @Column(name = "batch_id", nullable = false)
    private Long batchId;
    @Column(name = "location_id")
    private Long locationId;
    @Column(name = "weight_kg", nullable = false)
    private BigDecimal weightKg;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.BoxStatus status = Types.BoxStatus.IN_STORAGE;
    @Column(name = "picked_order_id")
    private Long pickedOrderId;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
    @Version
    private Long version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getBoxNo() { return boxNo; }
    public void setBoxNo(String boxNo) { this.boxNo = boxNo; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public Long getLocationId() { return locationId; }
    public void setLocationId(Long locationId) { this.locationId = locationId; }
    public BigDecimal getWeightKg() { return weightKg; }
    public void setWeightKg(BigDecimal weightKg) { this.weightKg = weightKg; }
    public Types.BoxStatus getStatus() { return status; }
    public void setStatus(Types.BoxStatus status) { this.status = status; }
    public Long getPickedOrderId() { return pickedOrderId; }
    public void setPickedOrderId(Long pickedOrderId) { this.pickedOrderId = pickedOrderId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
