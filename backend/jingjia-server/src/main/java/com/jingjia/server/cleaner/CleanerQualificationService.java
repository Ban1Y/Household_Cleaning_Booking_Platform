package com.jingjia.server.cleaner;

import com.jingjia.server.web.UtcTimes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/** 资质状态重算与过期调度共用服务。重算前调用方必须已持有 t_cleaner 行锁。 */
@Service
public class CleanerQualificationService {

    private static final Logger log = LoggerFactory.getLogger(CleanerQualificationService.class);
    static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Shanghai");

    private final CleanerCertificateMapper mapper;
    private final QualificationCalculator calculator;
    private final Clock clock;
    private final TransactionTemplate tx;

    public CleanerQualificationService(CleanerCertificateMapper mapper,
                                       QualificationCalculator calculator,
                                       Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.mapper = mapper;
        this.calculator = calculator;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public QualificationCalculator.Result recalculateLocked(long cleanerId, LocalDateTime now) {
        LocalDate today = LocalDate.now(clock.withZone(SERVICE_ZONE));
        List<QualificationCalculator.CertificateFact> facts = mapper.listQualificationCerts(cleanerId).stream()
                .map(row -> new QualificationCalculator.CertificateFact(
                        row.getCertType(), row.getReviewStatus(), row.getValidUntil()))
                .toList();
        QualificationCalculator.Result result = calculator.calculate(facts, today);
        mapper.updateQualification(cleanerId, result.qualificationStatus(),
                result.healthCertValidUntil(), now, now);
        return result;
    }

    public int scanExpired() {
        LocalDate today = LocalDate.now(clock.withZone(SERVICE_ZONE));
        int changed = 0;
        for (Long cleanerId : mapper.findExpiredApprovedCleanerIds(today)) {
            try {
                Boolean updated = tx.execute(status -> {
                    CleanerAccountRow cleaner = mapper.lockCleaner(cleanerId);
                    if (cleaner == null) {
                        return false;
                    }
                    if (!"APPROVED".equals(cleaner.getQualificationStatus())
                            || cleaner.getHealthCertValidUntil() == null
                            || !cleaner.getHealthCertValidUntil().isBefore(today)) {
                        return false;
                    }
                    LocalDateTime now = UtcTimes.nowUtc();
                    QualificationCalculator.Result result = recalculateLocked(cleanerId, now);
                    return !"APPROVED".equals(result.qualificationStatus());
                });
                if (Boolean.TRUE.equals(updated)) {
                    changed++;
                }
            } catch (DataAccessException e) {
                log.warn("资质过期重算跳过 cleanerId={} exception={}，下轮重试",
                        cleanerId, e.getClass().getSimpleName());
            } catch (RuntimeException e) {
                log.error("资质过期重算失败 cleanerId={}", cleanerId, e);
            }
        }
        return changed;
    }
}
