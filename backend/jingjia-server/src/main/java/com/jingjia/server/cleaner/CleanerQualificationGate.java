package com.jingjia.server.cleaner;

import java.time.LocalDate;

/** 共享资质门禁（规格 §4.3.3）：档期、建单、接单等读取路径统一调用。 */
public final class CleanerQualificationGate {

    private CleanerQualificationGate() {
    }

    public static boolean isQualified(boolean enabled, String qualificationStatus,
                                      LocalDate healthCertValidUntil, LocalDate today) {
        return enabled
                && "APPROVED".equals(qualificationStatus)
                && healthCertValidUntil != null
                && !healthCertValidUntil.isBefore(today);
    }

    public static boolean isQualified(CleanerAccountRow cleaner, LocalDate today) {
        return cleaner != null && isQualified(
                cleaner.isEnabled(), cleaner.getQualificationStatus(),
                cleaner.getHealthCertValidUntil(), today);
    }
}
