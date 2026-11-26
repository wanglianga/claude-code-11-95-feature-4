package com.fishport.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 买家订单：X 只收指定批次；Y 可接任一鳕鱼批次。首车出库后余量与第二车资格立即重算 */
@Entity
@Table(name = "buyer_orders")
public class BuyerOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_no", nullable = false, unique = true)
    private String orderNo;
    @Column(name = "buyer_code", nullable = false)
    private String buyerCode;
    @Column(name = "buyer_name", nullable = false)
    private String buyerName;
    @Column(name = "ready_at")
    private LocalDateTime readyAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.OrderStatus status = Types.OrderStatus.CREATED;
    @Column(name = "total_kg", nullable = false)
    private BigDecimal totalKg = BigDecimal.ZERO;
    @Column(name = "picked_kg", nullable = false)
    private BigDecimal pickedKg = BigDecimal.ZERO;
    @Column(name = "cancelled_kg", nullable = false)
    private BigDecimal cancelledKg = BigDecimal.ZERO;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
    @Version
    private Long version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public String getBuyerCode() { return buyerCode; }
    public void setBuyerCode(String buyerCode) { this.buyerCode = buyerCode; }
    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }
    public LocalDateTime getReadyAt() { return readyAt; }
    public void setReadyAt(LocalDateTime readyAt) { this.readyAt = readyAt; }
    public Types.OrderStatus getStatus() { return status; }
    public void setStatus(Types.OrderStatus status) { this.status = status; }
    public BigDecimal getTotalKg() { return totalKg; }
    public void setTotalKg(BigDecimal totalKg) { this.totalKg = totalKg; }
    public BigDecimal getPickedKg() { return pickedKg; }
    public void setPickedKg(BigDecimal pickedKg) { this.pickedKg = pickedKg; }
    public BigDecimal getCancelledKg() { return cancelledKg; }
    public void setCancelledKg(BigDecimal cancelledKg) { this.cancelledKg = cancelledKg; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
