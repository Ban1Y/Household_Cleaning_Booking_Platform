package com.jingjia.server.order.extension;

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
import com.jingjia.server.order.exception.OrderExceptionWriter;
import com.jingjia.server.order.lifecycle.OrderActionView;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 延时申请（规格 §4.5.2 extension、§4.8）。 */
@Service
public class ExtensionService {

    private static final Set<String> EXTENDABLE_STATES = Set.of("READY_FOR_SERVICE", "SERVICING");

    private final OrderLifecycleMapper orders;
    private final ExtensionMapper extensions;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final OrderExceptionWriter exceptions;

    public ExtensionService(OrderLifecycleMapper orders,
                            ExtensionMapper extensions,
                            UserMapper users,
                            CommandExecutor commands,
                            OrderExceptionWriter exceptions) {
        this.orders = orders;
        this.extensions = extensions;
        this.users = users;
        this.commands = commands;
        this.exceptions = exceptions;
    }

    public Role currentRole(long actorId) {
        return OrderAccess.requireRole(actorId, users, Role.CLEANER);
    }

    public CommandResult execute(long actorId, String rawOrderId, JsonNode body,
                                 String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        long orderId = OrderInputs.id(rawOrderId);
        InputValues.object(body, Set.of("expectedRowVersion", "targetEnd", "reason"));
        int version = InputValues.version(body, "expectedRowVersion");
        LocalDateTime targetEndUtc = InputValues.time(body, "targetEnd");
        String reason = InputValues.boundedText(body, "reason", 500);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, Role.CLEANER);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("expectedRowVersion", String.valueOf(version));
        digestBody.put("targetEnd", UtcTimes.format(targetEndUtc));
        digestBody.put("reason", reason);

        LocalDateTime[] conflictCommittedEnd = new LocalDateTime[1];
        try {
            return commands.execute(
                    CommandSpec.of("extendOrderRuntime", "POST",
                            "/api/v1/orders/" + orderId + "/extension"),
                    key,
                    digestBody,
                    requestId,
                    () -> apply(actorId, reference.getCleanerId(), orderId, version,
                            targetEndUtc, reason, requestId, conflictCommittedEnd),
                    (who, resource) -> replayVisible(who, resource));
        } catch (ApiException e) {
            if (e.errorCode() == ErrorCode.SLOT_CONFLICT) {
                LocalDateTime committedEnd = conflictCommittedEnd[0];
                if (committedEnd == null) {
                    OrderRow current = orders.find(orderId);
                    committedEnd = current == null ? null : current.getCommittedEnd();
                }
                if (committedEnd != null) {
                    exceptions.recordDeferral(orderId, requestId, targetEndUtc,
                            committedEnd, orders.dbNowUtc());
                }
            }
            throw e;
        }
    }

    private CommandOutcome<OrderActionView> apply(long actorId, long cleanerId, long orderId,
                                                  int version, LocalDateTime targetEndUtc,
                                                  String reason, String requestId,
                                                  LocalDateTime[] conflictCommittedEnd) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, Role.CLEANER);
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        if (!EXTENDABLE_STATES.contains(row.getState()) || row.getPendingQuoteId() != null) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        if (row.getRowVersion() != version) {
            throw ApiException.of(ErrorCode.ORDER_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }
        if (!targetEndUtc.isAfter(row.getCommittedEnd())) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/targetEnd", "targetEnd 必须晚于当前已承诺结束时间"));
        }
        if (extensions.countWindowsCovering(
                row.getCleanerId(), row.getOccupiedStart(), targetEndUtc) == 0) {
            throw ApiException.of(ErrorCode.WORK_WINDOW_VIOLATION);
        }
        if (extensions.countActiveConflictsExcluding(
                row.getCleanerId(), orderId, row.getOccupiedStart(), targetEndUtc) > 0) {
            conflictCommittedEnd[0] = row.getCommittedEnd();
            throw ApiException.of(ErrorCode.SLOT_CONFLICT);
        }
        LocalDateTime now = orders.dbNowUtc();
        LocalDateTime effectiveEnd = row.getEffectiveEnd().isAfter(targetEndUtc)
                ? row.getEffectiveEnd() : targetEndUtc;
        if (extensions.extend(orderId, version, targetEndUtc, effectiveEnd, now) != 1) {
            throw new IllegalStateException("锁内延时更新影响行数异常");
        }
        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction("EXTEND_RUNTIME");
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary(reason);
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);

        return CommandOutcome.ok(new OrderActionView(
                String.valueOf(orderId),
                row.getState(),
                String.valueOf(version + 1),
                UtcTimes.format(row.getServiceStart()),
                UtcTimes.format(row.getOccupiedStart()),
                UtcTimes.format(targetEndUtc),
                UtcTimes.format(effectiveEnd),
                UtcTimes.format(row.getAcceptDeadline()),
                UtcTimes.format(now)), String.valueOf(orderId));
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
