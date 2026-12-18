package com.jingjia.server.cleaner;

import java.time.LocalDate;
import java.time.LocalDateTime;

public class CleanerAccountRow {

    private Long userId;
    private String displayName;
    private boolean enabled;
    private Integer commuteMinutes;
    private Integer scheduleVersion;
    private String qualificationStatus;
    private LocalDate healthCertValidUntil;
    private LocalDateTime qualificationReviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Integer getCommuteMinutes() {
        return commuteMinutes;
    }

    public void setCommuteMinutes(Integer commuteMinutes) {
        this.commuteMinutes = commuteMinutes;
    }

    public Integer getScheduleVersion() {
        return scheduleVersion;
    }

    public void setScheduleVersion(Integer scheduleVersion) {
        this.scheduleVersion = scheduleVersion;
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

    public LocalDateTime getQualificationReviewedAt() {
        return qualificationReviewedAt;
    }

    public void setQualificationReviewedAt(LocalDateTime qualificationReviewedAt) {
        this.qualificationReviewedAt = qualificationReviewedAt;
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
