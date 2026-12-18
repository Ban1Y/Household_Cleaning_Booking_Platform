package com.jingjia.server.cleaner;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class QualificationCalculatorTest {

    private final QualificationCalculator calculator = new QualificationCalculator();
    private final LocalDate today = LocalDate.of(2026, 12, 19);

    private static QualificationCalculator.CertificateFact cert(String type, String status, LocalDate validUntil) {
        return new QualificationCalculator.CertificateFact(type, status, validUntil);
    }

    @Test
    void emptyCertificatesIsUnverified() {
        QualificationCalculator.Result result = calculator.calculate(List.of(), today);
        assertEquals("UNVERIFIED", result.qualificationStatus());
        assertNull(result.healthCertValidUntil());
    }

    @Test
    void validApprovedHealthCertIsApproved() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("HEALTH_CERT", "APPROVED", today)), today);
        assertEquals("APPROVED", result.qualificationStatus());
        assertEquals(today, result.healthCertValidUntil());
    }

    @Test
    void expiredHealthCertWithPendingCertIsPending() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("HEALTH_CERT", "APPROVED", today.minusDays(1)),
                cert("TRAINING_CERT", "PENDING", null)), today);
        assertEquals("PENDING", result.qualificationStatus());
        assertEquals(today.minusDays(1), result.healthCertValidUntil());
    }

    @Test
    void expiredHealthCertWithoutPendingIsExpired() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("HEALTH_CERT", "APPROVED", today.minusDays(1))), today);
        assertEquals("EXPIRED", result.qualificationStatus());
        assertEquals(today.minusDays(1), result.healthCertValidUntil());
    }

    @Test
    void rejectedCertificateIsRejected() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("ID_CARD", "REJECTED", null)), today);
        assertEquals("REJECTED", result.qualificationStatus());
        assertNull(result.healthCertValidUntil());
    }

    @Test
    void pendingBeatsRejected() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("ID_CARD", "REJECTED", null),
                cert("TRAINING_CERT", "PENDING", null)), today);
        assertEquals("PENDING", result.qualificationStatus());
    }

    @Test
    void expiredHealthCertBeatsRejected() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("HEALTH_CERT", "APPROVED", today.minusDays(2)),
                cert("ID_CARD", "REJECTED", null)), today);
        assertEquals("EXPIRED", result.qualificationStatus());
    }

    @Test
    void multipleApprovedHealthCertsUseMaxValidUntil() {
        LocalDate future = today.plusDays(180);
        LocalDate later = today.plusDays(365);
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("HEALTH_CERT", "APPROVED", today.minusDays(1)),
                cert("HEALTH_CERT", "APPROVED", future),
                cert("HEALTH_CERT", "APPROVED", later)), today);
        assertEquals("APPROVED", result.qualificationStatus());
        assertEquals(later, result.healthCertValidUntil());
    }

    @Test
    void approvedNonHealthCertDoesNotGrantApproved() {
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("TRAINING_CERT", "APPROVED", null)), today);
        assertEquals("UNVERIFIED", result.qualificationStatus());
        assertNull(result.healthCertValidUntil());
    }

    @Test
    void validApprovedHealthCertWinsOverAnyPending() {
        LocalDate future = today.plusDays(30);
        QualificationCalculator.Result result = calculator.calculate(List.of(
                cert("HEALTH_CERT", "APPROVED", future),
                cert("ID_CARD", "PENDING", null)), today);
        assertEquals("APPROVED", result.qualificationStatus());
        assertEquals(future, result.healthCertValidUntil());
    }
}
