package com.jingjia.server.availability;

import java.math.BigDecimal;
import java.time.LocalDate;

public class CleanerRow {

    private Long cleanerId;
    private String displayName;
    private Integer commuteMinutes;
    private boolean enabled;
    private String qualificationStatus;
    private LocalDate healthCertValidUntil;
    private Long ratingCount;
    private BigDecimal ratingAvg;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getQualificationStatus() {
        return qualificationStatus;
    }

    public void setQualificationStatus(String qualificationStatus) {
        this.qualificationStatus = qualificationStatus;
    }

    public LocalDate getHealthCertValidUntil() {
        return healthCertValidUntil;
    }

    public void setHealthCertValidUntil(LocalDate healthCertValidUntil) {
        this.healthCertValidUntil = healthCertValidUntil;
    }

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
