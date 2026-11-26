package com.fishport.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 温度监测记录：超限即冻结对应批次并生成转仓/退检任务，其他来源批次继续可售 */
@Entity
@Table(name = "temp_readings")
public class TempReading {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "location_id")
    private Long locationId;
    @Column(name = "batch_id")
    private Long batchId;
    @Column(name = "reading_c", nullable = false)
    private BigDecimal readingC;
    @Column(name = "limit_c", nullable = false)
    private BigDecimal limitC;
    @Column(nullable = false)
    private Boolean exceeded;
    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;
    private String note;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getLocationId() { return locationId; }
    public void setLocationId(Long locationId) { this.locationId = locationId; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public BigDecimal getReadingC() { return readingC; }
    public void setReadingC(BigDecimal readingC) { this.readingC = readingC; }
    public BigDecimal getLimitC() { return limitC; }
    public void setLimitC(BigDecimal limitC) { this.limitC = limitC; }
    public Boolean getExceeded() { return exceeded; }
    public void setExceeded(Boolean exceeded) { this.exceeded = exceeded; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
