package com.fishport.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;

/** 订单行：指定批次或 allow_any_batch 同温区同物种任一批次 */
@Entity
@Table(name = "buyer_order_lines")
public class BuyerOrderLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Column(name = "batch_id")
    private Long batchId;
    @Column(name = "species_code", nullable = false)
    private String speciesCode;
    @Column(name = "required_zone", nullable = false)
    @Enumerated(EnumType.STRING)
    private Types.Zone requiredZone;
    @Column(name = "allow_any_batch", nullable = false)
    private Boolean allowAnyBatch = false;
    @Column(name = "quantity_kg", nullable = false)
    private BigDecimal quantityKg;
    @Column(name = "unit_price_kg", nullable = false)
    private BigDecimal unitPriceKg = BigDecimal.ZERO;
    @Column(name = "picked_kg", nullable = false)
    private BigDecimal pickedKg = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.OrderLineStatus status = Types.OrderLineStatus.PLANNED;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public String getSpeciesCode() { return speciesCode; }
    public void setSpeciesCode(String speciesCode) { this.speciesCode = speciesCode; }
    public Types.Zone getRequiredZone() { return requiredZone; }
    public void setRequiredZone(Types.Zone requiredZone) { this.requiredZone = requiredZone; }
    public Boolean getAllowAnyBatch() { return allowAnyBatch; }
    public void setAllowAnyBatch(Boolean allowAnyBatch) { this.allowAnyBatch = allowAnyBatch; }
    public BigDecimal getQuantityKg() { return quantityKg; }
    public void setQuantityKg(BigDecimal quantityKg) { this.quantityKg = quantityKg; }
    public BigDecimal getUnitPriceKg() { return unitPriceKg; }
    public void setUnitPriceKg(BigDecimal unitPriceKg) { this.unitPriceKg = unitPriceKg; }
    public BigDecimal getPickedKg() { return pickedKg; }
    public void setPickedKg(BigDecimal pickedKg) { this.pickedKg = pickedKg; }
    public Types.OrderLineStatus getStatus() { return status; }
    public void setStatus(Types.OrderLineStatus status) { this.status = status; }
}
