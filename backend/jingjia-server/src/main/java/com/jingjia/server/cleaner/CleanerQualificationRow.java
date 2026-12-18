package com.jingjia.server.cleaner;

import java.time.LocalDate;
import java.time.LocalDateTime;

public class CleanerQualificationRow {

    private Long cleanerId;
    private String displayName;
    private boolean enabled;
    private String qualificationStatus;
    private LocalDate healthCertValidUntil;
    private LocalDateTime qualificationReviewedAt;
    private LocalDateTime updatedAt;
    private Long pendingCertificateCount;
    private Long approvedCertificateCount;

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

    public LocalDateTime getQualificationReviewedAt() {
        return qualificationReviewedAt;
    }

    public void setQualificationReviewedAt(LocalDateTime qualificationReviewedAt) {
        this.qualificationReviewedAt = qualificationReviewedAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getPendingCertificateCount() {
        return pendingCertificateCount;
    }

    public void setPendingCertificateCount(Long pendingCertificateCount) {
        this.pendingCertificateCount = pendingCertificateCount;
    }

    public Long getApprovedCertificateCount() {
        return approvedCertificateCount;
    }

    public void setApprovedCertificateCount(Long approvedCertificateCount) {
        this.approvedCertificateCount = approvedCertificateCount;
    }
}
