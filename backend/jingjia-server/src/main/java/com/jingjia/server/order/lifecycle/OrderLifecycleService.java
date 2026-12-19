package com.jingjia.server.order.lifecycle;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.cleaner.CleanerAccountRow;
import com.jingjia.server.cleaner.CleanerQualificationGate;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.order.OrderTimes;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service
public class OrderLifecycleService {

    private final OrderLifecycleMapper mapper;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final Clock clock;

    public OrderLifecycleService(OrderLifecycleMapper mapper, UserMapper users,
                                 CommandExecutor commands, Clock clock) {
        this.mapper = mapper;
        this.users = users;
        this.commands = commands;
        this.clock = clock;
    }

    public Role currentRole(long actorId, Role required) {
        return OrderAccess.requireRole(actorId, users, required);
    }

    public CommandResult execute(long actorId, String rawOrderId, OrderAction action,
                                 JsonNode body, String key, String requestId) {
        OrderAccess.requireRole(actorId, users, action.role());
        long orderId = OrderInputs.id(rawOrderId);
        ParsedAction parsed = validateBody(action, body);
        OrderRow reference = mapper.find(orderId);
        OrderAccess.requireVisible(reference, actorId, action.role());

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("expectedRowVersion", String.valueOf(parsed.version()));
        if (action == OrderAction.DECLINE) {
            digestBody.put("reason", parsed.reason());
        }

        return commands.execute(
                CommandSpec.of(action.operationId(), "POST",
                        "/api/v1/orders/" + orderId + "/" + action.pathSegment()),
                key,
                digestBody,
                requestId,
                () -> transition(actorId, reference.getCleanerId(), orderId, action,
                        parsed.version(), parsed.reason(), requestId),
                (who, resource) -> replayVisible(who, resource, action.role()));
    }

    private ParsedAction validateBody(OrderAction action, JsonNode body) {
        if (action == OrderAction.DECLINE) {
            InputValues.object(body, Set.of("expectedRowVersion", "reason"));
            int version = InputValues.version(body, "expectedRowVersion");
            return new ParsedAction(version, parseReason(body));
        }
        InputValues.object(body, Set.of("expectedRowVersion"));
        return new ParsedAction(InputValues.version(body, "expectedRowVersion"), null);
    }

    private CommandOutcome<OrderActionView> transition(long actorId, long cleanerId, long orderId,
                                                       OrderAction action, int version,
                                                       String declineReason, String requestId) {
        CleanerAccountRow cleaner = mapper.lockCleaner(cleanerId);
        OrderRow row = mapper.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, action.role());
        OrderAccess.requireRole(actorId, users, action.role());
        LocalDateTime now = mapper.dbNowUtc();

        if (action == OrderAction.ACCEPT) {
            if ("RESERVED".equals(row.getState()) && now.isAfter(row.getAcceptDeadline())) {
                throw ApiException.of(ErrorCode.ORDER_ACCEPT_EXPIRED);
            }
            if ("CANCELLED".equals(row.getState()) && mapper.countExpireAcceptLog(orderId) > 0) {
                throw ApiException.of(ErrorCode.ORDER_ACCEPT_EXPIRED);
            }
        }
        if (!action.fromStates().contains(row.getState())) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        if (row.getRowVersion() != version) {
            throw ApiException.of(ErrorCode.ORDER_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }
        if (action == OrderAction.ACCEPT) {
            LocalDate today = LocalDate.now(clock.withZone(OrderTimes.serviceZone()));
            if (cleaner == null || !CleanerQualificationGate.isQualified(cleaner, today)) {
                throw ApiException.of(ErrorCode.CLEANER_NOT_QUALIFIED,
                        "资质未通过或健康证已过期，暂不能接单");
            }
        }

        boolean active = !action.clearsReservation();
        int affected = mapper.transition(orderId, row.getState(), row.getRowVersion(),
                action.toState(), active, now);
        if (affected != 1) {
            throw new IllegalStateException("锁内状态迁移影响行数异常");
        }

        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(orderId);
        stateLog.setFromState(row.getState());
        stateLog.setToState(action.toState());
        stateLog.setAction(action.logAction());
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        mapper.insertStateLog(stateLog);

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction(action.logAction());
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary(action == OrderAction.DECLINE
                ? declineReason
                : action.logAction());
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        mapper.insertOperation(operation);

        return CommandOutcome.ok(new OrderActionView(
                String.valueOf(orderId),
                action.toState(),
                String.valueOf(row.getRowVersion() + 1),
                UtcTimes.format(row.getServiceStart()),
                UtcTimes.format(row.getOccupiedStart()),
                UtcTimes.format(row.getCommittedEnd()),
                UtcTimes.format(row.getEffectiveEnd()),
                UtcTimes.format(row.getAcceptDeadline()),
                UtcTimes.format(now)), String.valueOf(orderId));
    }

    private boolean replayVisible(long actorId, String resourceId, Role requiredRole) {
        if (resourceId == null) {
            return false;
        }
        try {
            OrderRow row = mapper.find(Long.parseLong(resourceId));
            return OrderAccess.visible(row, actorId, requiredRole);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String parseReason(JsonNode body) {        String value = InputValues.text(body, "reason");
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/reason", "不得含控制字符"));
        }
        String stripped = value.strip();
        if (stripped.isEmpty() || stripped.codePointCount(0, stripped.length()) > 500) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/reason", "去除首尾空白后必须为 1—500 字符"));
        }
        return stripped;
    }

    private record ParsedAction(int version, String reason) {
    }
}
