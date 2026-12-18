package com.jingjia.server.catalog;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ServiceItemTierRow {

    private Long id;
    private Long itemId;
    private Integer tierNo;
    private BigDecimal minAreaSqm;
    private BigDecimal maxAreaSqm;
    private BigDecimal price;
    private Integer durationMinutes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public ServiceItemTierRow() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getItemId() {
        return itemId;
    }

    public void setItemId(Long itemId) {
        this.itemId = itemId;
    }

    public Integer getTierNo() {
        return tierNo;
    }

    public void setTierNo(Integer tierNo) {
        this.tierNo = tierNo;
    }

    public BigDecimal getMinAreaSqm() {
        return minAreaSqm;
    }

    public void setMinAreaSqm(BigDecimal minAreaSqm) {
        this.minAreaSqm = minAreaSqm;
    }

    public BigDecimal getMaxAreaSqm() {
        return maxAreaSqm;
    }

    public void setMaxAreaSqm(BigDecimal maxAreaSqm) {
        this.maxAreaSqm = maxAreaSqm;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(Integer durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
