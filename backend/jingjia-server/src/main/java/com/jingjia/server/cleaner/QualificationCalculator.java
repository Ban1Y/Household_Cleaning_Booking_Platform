package com.jingjia.server.cleaner;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/** 资质状态重算算法（规格 §4.3.3，确定性）。 */
@Component
public class QualificationCalculator {

    public record CertificateFact(String certType, String reviewStatus, LocalDate validUntil) {
    }

    public record Result(String qualificationStatus, LocalDate healthCertValidUntil) {
    }

    public Result calculate(List<CertificateFact> certificates, LocalDate today) {
        boolean validApprovedHealth = false;
        boolean approvedHealthAny = false;
        boolean pendingAny = false;
        boolean rejectedAny = false;
        LocalDate maxApprovedHealthUntil = null;

        for (CertificateFact cert : certificates) {
            if ("PENDING".equals(cert.reviewStatus())) {
                pendingAny = true;
            }
            if ("REJECTED".equals(cert.reviewStatus())) {
                rejectedAny = true;
            }
            if ("HEALTH_CERT".equals(cert.certType()) && "APPROVED".equals(cert.reviewStatus())) {
                approvedHealthAny = true;
                LocalDate validUntil = cert.validUntil();
                if (validUntil != null) {
                    if (maxApprovedHealthUntil == null || validUntil.isAfter(maxApprovedHealthUntil)) {
                        maxApprovedHealthUntil = validUntil;
                    }
                    if (!validUntil.isBefore(today)) {
                        validApprovedHealth = true;
                    }
                }
            }
        }

        String status;
        if (validApprovedHealth) {
            status = "APPROVED";
        } else if (pendingAny) {
            status = "PENDING";
        } else if (approvedHealthAny) {
            status = "EXPIRED";
        } else if (rejectedAny) {
            status = "REJECTED";
        } else {
            status = "UNVERIFIED";
        }
        return new Result(status, maxApprovedHealthUntil);
    }
}
