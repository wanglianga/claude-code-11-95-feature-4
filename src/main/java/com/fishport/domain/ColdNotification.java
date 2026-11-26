package com.fishport.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 冷库通知：批次状态、订单变化、任务与门岗事件；买家交付承诺据此携带最新批次状态 */
@Entity
@Table(name = "cold_notifications")
public class ColdNotification {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.ColdNotificationType type;
    @Column(nullable = false, length = 512)
    private String message;
    @Column(name = "batch_id")
    private Long batchId;
    @Column(name = "order_id")
    private Long orderId;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public ColdNotification() {
    }

    public ColdNotification(Types.ColdNotificationType type, String message, Long batchId, Long orderId) {
        this.type = type;
        this.message = message;
        this.batchId = batchId;
        this.orderId = orderId;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Types.ColdNotificationType getType() { return type; }
    public void setType(Types.ColdNotificationType type) { this.type = type; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
