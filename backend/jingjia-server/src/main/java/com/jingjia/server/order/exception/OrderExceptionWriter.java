package com.jingjia.server.order.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 异常记录写入器：按 (order_id, request_id, type) 去重，存在则复用，否则插入。
 *
 * <p>完工超时记录参与业务事务；延时冲突记录在命令失败回滚后以独立事务保留。
 */
@Service
public class OrderExceptionWriter {

    private static final Logger log = LoggerFactory.getLogger(OrderExceptionWriter.class);

    public static final String DEFERRAL_SLOT_CONFLICT = "DEFERRAL_SLOT_CONFLICT";
    public static final String OVER_PLAN_COMPLETION = "OVER_PLAN_COMPLETION";

    private final OrderExceptionMapper mapper;
    private final TransactionTemplate requiresNew;

    public OrderExceptionWriter(OrderExceptionMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.requiresNew = new TransactionTemplate(manager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNew.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** 完工超时异常：与完工命令处于同一事务，命令回滚时记录一并回滚。 */
    public OrderExceptionRow recordOverPlan(long orderId, String requestId,
                                            LocalDateTime committedEnd, LocalDateTime actualFinish,
                                            LocalDateTime recordedAt) {
        OrderExceptionRow existing = mapper.find(orderId, requestId, OVER_PLAN_COMPLETION);
        if (existing != null) {
            return existing;
        }
        int minutes = overPlanMinutes(committedEnd, actualFinish);
        OrderExceptionRow row = new OrderExceptionRow();
        row.setType(OVER_PLAN_COMPLETION);
        row.setOrderId(orderId);
        row.setRequestId(requestId);
        row.setCommittedEnd(committedEnd);
        row.setActualFinish(actualFinish);
        row.setOverPlanMinutes(minutes);
        row.setRecordedAt(recordedAt);
        row.setCreatedAt(recordedAt);
        mapper.insertIfAbsent(row);
        OrderExceptionRow saved = mapper.find(orderId, requestId, OVER_PLAN_COMPLETION);
        return saved != null ? saved : row;
    }

    /** 延时冲突异常：由调用方在失败命令事务结束后触发，使用独立事务确保记录保留。 */
    public boolean recordDeferral(long orderId, String requestId,
                                  LocalDateTime requestedTargetEnd, LocalDateTime committedEnd,
                                  LocalDateTime recordedAt) {
        try {
            requiresNew.executeWithoutResult(status -> {
                if (mapper.find(orderId, requestId, DEFERRAL_SLOT_CONFLICT) != null) {
                    return;
                }
                OrderExceptionRow row = new OrderExceptionRow();
                row.setType(DEFERRAL_SLOT_CONFLICT);
                row.setOrderId(orderId);
                row.setRequestId(requestId);
                row.setRequestedTargetEnd(requestedTargetEnd);
                row.setCommittedEnd(committedEnd);
                row.setRecordedAt(recordedAt);
                row.setCreatedAt(recordedAt);
                mapper.insertIfAbsent(row);
            });
            return true;
        } catch (DataAccessException e) {
            log.error("延时冲突异常登记失败 orderId={} requestId={} exception={}",
                    orderId, requestId, e.getClass().getSimpleName());
            return false;
        }
    }

    static int overPlanMinutes(LocalDateTime committedEnd, LocalDateTime actualFinish) {
        long millis = Duration.between(committedEnd, actualFinish).toMillis();
        if (millis <= 0) {
            return 1;
        }
        long minutes = (millis + 59_999L) / 60_000L;
        return (int) Math.min(Integer.MAX_VALUE, minutes);
    }
}
