package com.jingjia.server.user.admin;

import java.time.LocalDate;

public class CleanerStateRow {

    private Long userId;
    private String displayName;
    private boolean enabled;
    private String qualificationStatus;
    private LocalDate healthCertValidUntil;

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
}
