package com.fishport.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 卸货批次：来源航次/卸货记录清楚，按要求温区入库。
 * 封签复核通过前批次不可拣货；温度超限时置 FROZEN 并生成转仓/退检任务。
 */
@Entity
@Table(name = "cold_batches")
public class ColdBatch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "batch_no", nullable = false, unique = true)
    private String batchNo;
    @Column(name = "voyage_id")
    private Long voyageId;
    @Column(name = "unload_record_id")
    private Long unloadRecordId;
    @Column(name = "vessel_no")
    private String vesselNo;
    @Column(name = "species_code", nullable = false)
    private String speciesCode;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.Zone zone;
    @Column(name = "required_temp_c", nullable = false)
    private BigDecimal requiredTempC;
    @Column(name = "total_kg", nullable = false)
    private BigDecimal totalKg;
    @Column(name = "box_count", nullable = false)
    private Integer boxCount;
    @Column(name = "seal_required", nullable = false)
    private Boolean sealRequired = true;
    @Column(name = "seal_review_min", nullable = false)
    private Integer sealReviewMin = 0;
    @Column(name = "hold_until")
    private LocalDateTime holdUntil;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.BatchStatus status = Types.BatchStatus.PLANNED;
    @Column(name = "planned_location_id")
    private Long plannedLocationId;
    @Column(name = "inbound_at")
    private LocalDateTime inboundAt;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
    @Version
    private Long version;

    public boolean sellable() {
        return status == Types.BatchStatus.IN_STORAGE;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getBatchNo() { return batchNo; }
    public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
    public Long getVoyageId() { return voyageId; }
    public void setVoyageId(Long voyageId) { this.voyageId = voyageId; }
    public Long getUnloadRecordId() { return unloadRecordId; }
    public void setUnloadRecordId(Long unloadRecordId) { this.unloadRecordId = unloadRecordId; }
    public String getVesselNo() { return vesselNo; }
    public void setVesselNo(String vesselNo) { this.vesselNo = vesselNo; }
    public String getSpeciesCode() { return speciesCode; }
    public void setSpeciesCode(String speciesCode) { this.speciesCode = speciesCode; }
    public Types.Zone getZone() { return zone; }
    public void setZone(Types.Zone zone) { this.zone = zone; }
    public BigDecimal getRequiredTempC() { return requiredTempC; }
    public void setRequiredTempC(BigDecimal requiredTempC) { this.requiredTempC = requiredTempC; }
    public BigDecimal getTotalKg() { return totalKg; }
    public void setTotalKg(BigDecimal totalKg) { this.totalKg = totalKg; }
    public Integer getBoxCount() { return boxCount; }
    public void setBoxCount(Integer boxCount) { this.boxCount = boxCount; }
    public Boolean getSealRequired() { return sealRequired; }
    public void setSealRequired(Boolean sealRequired) { this.sealRequired = sealRequired; }
    public Integer getSealReviewMin() { return sealReviewMin; }
    public void setSealReviewMin(Integer sealReviewMin) { this.sealReviewMin = sealReviewMin; }
    public LocalDateTime getHoldUntil() { return holdUntil; }
    public void setHoldUntil(LocalDateTime holdUntil) { this.holdUntil = holdUntil; }
    public Types.BatchStatus getStatus() { return status; }
    public void setStatus(Types.BatchStatus status) { this.status = status; }
    public Long getPlannedLocationId() { return plannedLocationId; }
    public void setPlannedLocationId(Long plannedLocationId) { this.plannedLocationId = plannedLocationId; }
    public LocalDateTime getInboundAt() { return inboundAt; }
    public void setInboundAt(LocalDateTime inboundAt) { this.inboundAt = inboundAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
