package com.jingjia.server.availability;

import java.math.BigDecimal;

public class CleanerRow {

    private Long cleanerId;
    private String displayName;
    private Integer commuteMinutes;
    private Long ratingCount;
    private BigDecimal ratingAvg;

    public Long getCleanerId() {
        return cleanerId;
    }

    public void setCleanerId(Long cleanerId) {
        this.cleanerId = cleanerId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public Integer getCommuteMinutes() {
        return commuteMinutes;
    }

    public void setCommuteMinutes(Integer commuteMinutes) {
        this.commuteMinutes = commuteMinutes;
    }

    public Long getRatingCount() {
        return ratingCount;
    }

    public void setRatingCount(Long ratingCount) {
        this.ratingCount = ratingCount;
    }

    public BigDecimal getRatingAvg() {
        return ratingAvg;
    }

    public void setRatingAvg(BigDecimal ratingAvg) {
        this.ratingAvg = ratingAvg;
    }
}
