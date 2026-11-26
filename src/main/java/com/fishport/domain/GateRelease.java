package com.fishport.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 门岗放行：一车一单；放行前校验付款足额与拣货箱归属 */
@Entity
@Table(name = "gate_releases")
public class GateRelease {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "release_no", nullable = false, unique = true)
    private String releaseNo;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Column(name = "car_no", nullable = false)
    private String carNo;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.GateStatus status = Types.GateStatus.PENDING;
    @Column(name = "released_at")
    private LocalDateTime releasedAt;
    private String actor;
    private String remark;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getReleaseNo() { return releaseNo; }
    public void setReleaseNo(String releaseNo) { this.releaseNo = releaseNo; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getCarNo() { return carNo; }
    public void setCarNo(String carNo) { this.carNo = carNo; }
    public Types.GateStatus getStatus() { return status; }
    public void setStatus(Types.GateStatus status) { this.status = status; }
    public LocalDateTime getReleasedAt() { return releasedAt; }
    public void setReleasedAt(LocalDateTime releasedAt) { this.releasedAt = releasedAt; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
