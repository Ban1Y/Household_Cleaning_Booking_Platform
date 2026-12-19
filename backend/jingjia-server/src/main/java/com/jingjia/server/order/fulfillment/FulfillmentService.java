package com.jingjia.server.order.fulfillment;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.order.RulesSnapshot;
import com.jingjia.server.order.exception.OrderExceptionRow;
import com.jingjia.server.order.exception.OrderExceptionWriter;
import com.jingjia.server.order.lifecycle.OrderActionView;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.order.quote.QuoteMapper;
import com.jingjia.server.order.quote.QuoteRow;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 开工与完工（规格 §4.5.2 start/complete、§6.6.4）。 */
@Service
public class FulfillmentService {

    private final OrderLifecycleMapper orders;
    private final QuoteMapper quotes;
    private final FulfillmentMapper writes;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final ObjectMapper objectMapper;
    private final OrderExceptionWriter exceptions;

    public FulfillmentService(OrderLifecycleMapper orders,
                              QuoteMapper quotes,
                              FulfillmentMapper writes,
                              UserMapper users,
                              CommandExecutor commands,
                              ObjectMapper objectMapper,
                              OrderExceptionWriter exceptions) {
        this.orders = orders;
        this.quotes = quotes;
        this.writes = writes;
        this.users = users;
        this.commands = commands;
        this.objectMapper = objectMapper;
        this.exceptions = exceptions;
    }

    public Role currentRole(long actorId) {
        return OrderAccess.requireRole(actorId, users, Role.CLEANER);
    }

    public CommandResult start(long actorId, String rawOrderId, JsonNode body,
                               String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        long orderId = OrderInputs.id(rawOrderId);
        FulfillmentInputs.Start input = FulfillmentInputs.start(body);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, Role.CLEANER);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("expectedRowVersion", String.valueOf(input.version()));
        return commands.execute(
                CommandSpec.of("startOrderService", "POST",
                        "/api/v1/orders/" + orderId + "/start"),
                key,
                digestBody,
                requestId,
                () -> startLocked(actorId, reference.getCleanerId(), orderId, input, requestId),
                (who, resource) -> replayVisible(who, resource));
    }

    public CommandResult complete(long actorId, String rawOrderId, JsonNode body,
                                  String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        long orderId = OrderInputs.id(rawOrderId);
        FulfillmentInputs.Completion input = FulfillmentInputs.completion(body);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, Role.CLEANER);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("expectedRowVersion", String.valueOf(input.version()));
        digestBody.put("actualFinish", UtcTimes.format(input.actualFinish()));
        digestBody.put("serviceResult", input.serviceResult());
        return commands.execute(
                CommandSpec.of("completeOrder", "POST",
                        "/api/v1/orders/" + orderId + "/complete"),
                key,
                digestBody,
                requestId,
                () -> completeLocked(actorId, reference.getCleanerId(), orderId, input, requestId),
                (who, resource) -> replayVisible(who, resource));
    }

    private CommandOutcome<OrderActionView> startLocked(long actorId, long cleanerId, long orderId,
                                                        FulfillmentInputs.Start input,
                                                        String requestId) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, Role.CLEANER);
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        if (!"READY_FOR_SERVICE".equals(row.getState())
                || row.getPendingQuoteId() != null
                || row.getApprovedQuoteId() == null) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        if (row.getRowVersion() != input.version()) {
            throw ApiException.of(ErrorCode.ORDER_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }
        QuoteRow approved = quotes.lock(orderId, row.getApprovedQuoteId());
        if (approved == null || !"CONFIRMED".equals(approved.getStatus())) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        LocalDateTime now = orders.dbNowUtc();
        RulesSnapshot rules = objectMapper.readValue(row.getRulesSnapshotJson(), RulesSnapshot.class);
        LocalDateTime requiredEnd = now.plusMinutes(
                (long) approved.getTotalMinutes() + rules.bufferAfterMinutes());
        if (requiredEnd.isAfter(row.getCommittedEnd())) {
            throw ApiException.of(ErrorCode.SERVICE_TIME_INSUFFICIENT);
        }
        if (writes.start(orderId, input.version(), now) != 1) {
            throw new IllegalStateException("锁内开工更新影响行数异常");
        }
        insertStateLog(orderId, "READY_FOR_SERVICE", "SERVICING", "START_ORDER",
                actorId, requestId, now);
        insertOperation(orderId, "START_ORDER", actorId,
                "START_ORDER actualStart=" + UtcTimes.format(now), requestId, now);
        OrderActionView view = new OrderActionView(
                String.valueOf(orderId),
                "SERVICING",
                String.valueOf(input.version() + 1),
                UtcTimes.format(row.getServiceStart()),
                UtcTimes.format(row.getOccupiedStart()),
                UtcTimes.format(row.getCommittedEnd()),
                UtcTimes.format(row.getEffectiveEnd()),
                UtcTimes.format(row.getAcceptDeadline()),
                UtcTimes.format(now));
        return CommandOutcome.ok(view, String.valueOf(orderId));
    }

    private CommandOutcome<CompleteActionView> completeLocked(long actorId, long cleanerId, long orderId,
                                                              FulfillmentInputs.Completion input,
                                                              String requestId) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, Role.CLEANER);
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        if (!"SERVICING".equals(row.getState()) || row.getPendingQuoteId() != null) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        if (row.getRowVersion() != input.version()) {
            throw ApiException.of(ErrorCode.ORDER_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }
        if (row.getActualStart() == null) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        LocalDateTime now = orders.dbNowUtc();
        LocalDateTime actualFinish = input.actualFinish();
        if (actualFinish.isBefore(row.getActualStart()) || actualFinish.isAfter(now)) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/actualFinish", "必须不早于开工时间且不晚于当前时间"));
        }
        if (writes.complete(orderId, input.version(), actualFinish,
                input.serviceResult(), now) != 1) {
            throw new IllegalStateException("锁内完工更新影响行数异常");
        }
        Integer overPlanMinutes = null;
        String exceptionId = null;
        if (actualFinish.isAfter(row.getCommittedEnd())) {
            OrderExceptionRow exception = exceptions.recordOverPlan(
                    orderId, requestId, row.getCommittedEnd(), actualFinish, now);
            overPlanMinutes = exception.getOverPlanMinutes();
            exceptionId = String.valueOf(exception.getId());
        }
        insertStateLog(orderId, "SERVICING", "COMPLETED", "COMPLETE_ORDER",
                actorId, requestId, now);
        insertOperation(orderId, "COMPLETE_ORDER", actorId,
                "COMPLETE_ORDER actualFinish=" + UtcTimes.format(actualFinish), requestId, now);
        OrderActionView base = new OrderActionView(
                String.valueOf(orderId),
                "COMPLETED",
                String.valueOf(input.version() + 1),
                UtcTimes.format(row.getServiceStart()),
                UtcTimes.format(row.getOccupiedStart()),
                UtcTimes.format(row.getCommittedEnd()),
                UtcTimes.format(row.getEffectiveEnd()),
                UtcTimes.format(row.getAcceptDeadline()),
                UtcTimes.format(now));
        return CommandOutcome.ok(
                CompleteActionView.from(base, overPlanMinutes, exceptionId),
                String.valueOf(orderId));
    }

    private void insertStateLog(long orderId, String from, String to, String action,
                                long actorId, String requestId, LocalDateTime now) {
        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(orderId);
        stateLog.setFromState(from);
        stateLog.setToState(to);
        stateLog.setAction(action);
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        orders.insertStateLog(stateLog);
    }

    private void insertOperation(long orderId, String action, long actorId,
                                 String summary, String requestId, LocalDateTime now) {
        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction(action);
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary(summary);
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);
    }

    private boolean replayVisible(long actorId, String resourceId) {
        if (resourceId == null) {
            return false;
        }
        try {
            OrderRow row = orders.find(Long.parseLong(resourceId));
            return OrderAccess.visible(row, actorId, Role.CLEANER);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
