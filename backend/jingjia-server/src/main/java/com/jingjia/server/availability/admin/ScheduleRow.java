package com.jingjia.server.availability.admin;

import java.time.LocalDate;

public class ScheduleRow {

    private Long cleanerId;
    private String displayName;
    private boolean enabled;
    private String qualificationStatus;
    private LocalDate healthCertValidUntil;
    private Integer scheduleVersion;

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

    public Integer getScheduleVersion() {
        return scheduleVersion;
    }

    public void setScheduleVersion(Integer scheduleVersion) {
        this.scheduleVersion = scheduleVersion;
    }
}
