package com.jingjia.server.order.quote;

import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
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

/** 报价过期处理：候选读取与逐单事务分离，锁超时跳过下轮重试。 */
@Service
public class QuoteExpiryService {

    private static final Logger log = LoggerFactory.getLogger(QuoteExpiryService.class);

    private final QuoteMapper quotes;
    private final OrderLifecycleMapper orders;
    private final TransactionTemplate transaction;

    public QuoteExpiryService(QuoteMapper quotes, OrderLifecycleMapper orders,
                              PlatformTransactionManager manager) {
        this.quotes = quotes;
        this.orders = orders;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public int scan() {
        List<QuoteRow> candidates;
        try {
            candidates = quotes.expiredCandidates();
        } catch (DataAccessException e) {
            log.warn("报价过期候选读取失败 exception={}; 下轮重试", e.getClass().getSimpleName());
            return 0;
        }
        int changed = 0;
        for (QuoteRow candidate : candidates) {
            try {
                if (expire(candidate.getOrderId(), candidate.getId(), candidate.getVersion())) {
                    changed++;
                }
            } catch (DataAccessException e) {
                log.warn("报价过期处理失败 orderId={} quoteId={} exception={}; 下轮重试",
                        candidate.getOrderId(), candidate.getId(), e.getClass().getSimpleName());
            }
        }
        return changed;
    }

    public boolean expire(long orderId, long quoteId, int expectedVersion) {
        OrderRow reference = orders.find(orderId);
        if (reference == null) {
            return false;
        }
        Boolean result = transaction.execute(status ->
                expireInTransaction(orderId, reference.getCleanerId(), quoteId, expectedVersion));
        return Boolean.TRUE.equals(result);
    }

    private boolean expireInTransaction(long orderId, long cleanerId, long quoteId, int expectedVersion) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        QuoteRow quote = quotes.lock(orderId, quoteId);
        if (quote == null || quote.getVersion() != expectedVersion
                || !"PENDING".equals(quote.getStatus())) {
            return false;
        }
        LocalDateTime now = orders.dbNowUtc();
        if (!now.isAfter(quote.getExpiresAt())) {
            return false;
        }
        if (quotes.expire(quoteId, now) != 1) {
            throw new IllegalStateException("报价过期更新影响行数异常");
        }
        if (row == null || row.getPendingQuoteId() == null
                || !row.getPendingQuoteId().equals(quoteId)) {
            return true;
        }
        Long actorId = orders.systemSchedulerId();
        if (actorId == null) {
            throw new IllegalStateException("系统账号 system_scheduler 不存在");
        }
        String newState = "INITIAL".equals(quote.getPurpose()) && row.getApprovedQuoteId() == null
                ? "ARRIVED" : "SERVICING";
        LocalDateTime effectiveEnd = max(row.getCommittedEnd(), approvedTargetEnd(row));
        if (quotes.updateOrderOnQuote(orderId, row.getRowVersion(), newState,
                row.getApprovedQuoteId(), null, effectiveEnd, row.getQuoteSeq(), now) != 1) {
            throw new IllegalStateException("报价过期回退订单影响行数异常");
        }
        String requestId = "scheduler:quoteExpiry:" + UUID.randomUUID();

        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(orderId);
        stateLog.setFromState(row.getState());
        stateLog.setToState(newState);
        stateLog.setAction("expireQuote");
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        orders.insertStateLog(stateLog);

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction("EXPIRE_QUOTE");
        operation.setQuoteId(quoteId);
        operation.setActorId(actorId);
        operation.setPayloadSummary("EXPIRE_QUOTE v" + quote.getVersion());
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);
        return true;
    }

    private LocalDateTime approvedTargetEnd(OrderRow row) {
        if (row.getApprovedQuoteId() == null) {
            return row.getCommittedEnd();
        }
        QuoteRow approved = quotes.find(row.getId(), row.getApprovedQuoteId());
        return approved == null ? row.getCommittedEnd() : approved.getTargetEnd();
    }

    private static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }
}
