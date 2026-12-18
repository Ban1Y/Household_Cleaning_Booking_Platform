package com.jingjia.server.user.admin;

public record AdminUserView(
        String userId,
        String loginName,
        String role,
        boolean enabled,
        String version,
        String cleanerName,
        String qualificationStatus,
        String healthCertValidUntil,
        String createdAt,
        String updatedAt) {
}
