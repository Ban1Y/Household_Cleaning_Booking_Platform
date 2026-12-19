package com.jingjia.server.order.lifecycle;

import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** 接单过期处理：候选读取与逐单事务分离，锁超时跳过下一 tick 重试。 */
@Service
public class AcceptExpiryService {

    private static final Logger log = LoggerFactory.getLogger(AcceptExpiryService.class);

    private final OrderLifecycleMapper mapper;
    private final TransactionTemplate transaction;

    public AcceptExpiryService(OrderLifecycleMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public int scan() {
        List<Long> candidates;
        try {
            candidates = mapper.expiredAcceptCandidates();
        } catch (DataAccessException e) {
            log.warn("接单过期候选读取失败 exception={}; 下轮重试", e.getClass().getSimpleName());
            return 0;
        }
        int changed = 0;
        for (Long orderId : candidates) {
            try {
                if (expire(orderId)) {
                    changed++;
                }
            } catch (DataAccessException e) {
                log.warn("接单过期处理失败 orderId={} exception={}; 下轮重试",
                        orderId, e.getClass().getSimpleName());
            }
        }
        return changed;
    }

    public boolean expire(long orderId) {
        OrderRow reference = mapper.find(orderId);
        if (reference == null) {
            return false;
        }
        Boolean result = transaction.execute(status -> expireInTransaction(orderId, reference.getCleanerId()));
        return Boolean.TRUE.equals(result);
    }

    private boolean expireInTransaction(long orderId, long cleanerId) {
        mapper.lockCleaner(cleanerId);
        OrderRow row = mapper.lockOrder(orderId);
        if (row == null || !"RESERVED".equals(row.getState())) {
            return false;
        }
        LocalDateTime now = mapper.dbNowUtc();
        if (!now.isAfter(row.getAcceptDeadline())) {
            return false;
        }
        Long actorId = mapper.systemSchedulerId();
        if (actorId == null) {
            throw new IllegalStateException("系统账号 system_scheduler 不存在");
        }
        String requestId = "scheduler:acceptExpiry:" + UUID.randomUUID();
        if (mapper.transition(orderId, "RESERVED", row.getRowVersion(), "CANCELLED", false, now) != 1) {
            throw new IllegalStateException("接单过期更新影响行数异常");
        }

        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(orderId);
        stateLog.setFromState("RESERVED");
        stateLog.setToState("CANCELLED");
        stateLog.setAction("expireAccept");
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        mapper.insertStateLog(stateLog);

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction("EXPIRE_ACCEPT");
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary("acceptDeadline reached");
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        mapper.insertOperation(operation);
        return true;
    }
}
