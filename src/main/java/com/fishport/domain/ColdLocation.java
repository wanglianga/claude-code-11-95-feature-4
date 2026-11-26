package com.fishport.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 温区库位：CHILL 2℃ / FROZEN -18℃ / QUARANTINE 待检区；待检区容量不限 */
@Entity
@Table(name = "cold_locations")
public class ColdLocation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "location_no", nullable = false, unique = true)
    private String locationNo;
    @Column(nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Types.Zone zone;
    @Column(name = "temp_c", nullable = false)
    private BigDecimal tempC;
    @Column(name = "capacity_kg")
    private BigDecimal capacityKg;
    @Column(nullable = false)
    private Boolean active = true;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getLocationNo() { return locationNo; }
    public void setLocationNo(String locationNo) { this.locationNo = locationNo; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Types.Zone getZone() { return zone; }
    public void setZone(Types.Zone zone) { this.zone = zone; }
    public BigDecimal getTempC() { return tempC; }
    public void setTempC(BigDecimal tempC) { this.tempC = tempC; }
    public BigDecimal getCapacityKg() { return capacityKg; }
    public void setCapacityKg(BigDecimal capacityKg) { this.capacityKg = capacityKg; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
