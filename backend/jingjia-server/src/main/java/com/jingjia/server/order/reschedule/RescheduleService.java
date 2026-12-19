package com.jingjia.server.order.reschedule;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.order.BookingItemSnapshot;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderTimes;
import com.jingjia.server.order.RulesSnapshot;
import com.jingjia.server.order.lifecycle.OrderActionView;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class RescheduleService {

    private static final Set<String> RESCHEDULABLE_STATES = Set.of("RESERVED", "ACCEPTED");

    private final RescheduleMapper mapper;
    private final OrderLifecycleMapper orders;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final ObjectMapper objectMapper;

    public RescheduleService(RescheduleMapper mapper,
                             OrderLifecycleMapper orders,
                             UserMapper users,
                             CommandExecutor commands,
                             ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.orders = orders;
        this.users = users;
        this.commands = commands;
        this.objectMapper = objectMapper;
    }

    public Role currentRole(long actorId) {
        return OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
    }

    public CommandResult execute(long actorId, String rawOrderId, JsonNode body,
                                 String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
        long orderId = OrderInputs.id(rawOrderId);
        InputValues.object(body, Set.of("expectedRowVersion", "serviceStart"));
        int version = InputValues.version(body, "expectedRowVersion");
        LocalDateTime serviceStartUtc = InputValues.time(body, "serviceStart");
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, Role.EMPLOYER);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("expectedRowVersion", String.valueOf(version));
        digestBody.put("serviceStart", UtcTimes.format(serviceStartUtc));

        return commands.execute(
                CommandSpec.of("rescheduleOrder", "POST",
                        "/api/v1/orders/" + orderId + "/reschedule"),
                key,
                digestBody,
                requestId,
                () -> apply(actorId, reference.getCleanerId(), orderId, version, serviceStartUtc, requestId),
                (who, resource) -> replayVisible(who, resource));
    }

    private CommandOutcome<OrderActionView> apply(long actorId, long cleanerId, long orderId,
                                                  int version, LocalDateTime newServiceStart,
                                                  String requestId) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, Role.EMPLOYER);
        OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
        if (!RESCHEDULABLE_STATES.contains(row.getState())) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        if (row.getRowVersion() != version) {
            throw ApiException.of(ErrorCode.ORDER_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }
        LocalDateTime now = orders.dbNowUtc();
        if (!newServiceStart.isAfter(now)) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/serviceStart", "serviceStart 必须晚于当前时间"));
        }

        RulesSnapshot rules = objectMapper.readValue(row.getRulesSnapshotJson(), RulesSnapshot.class);
        List<BookingItemSnapshot> items = objectMapper.readValue(
                row.getBookingItemsJson(), new TypeReference<List<BookingItemSnapshot>>() {
                });
        int totalMinutes = 0;
        for (BookingItemSnapshot item : items) {
            totalMinutes = Math.addExact(totalMinutes, item.lineMinutes());
        }
        Instant startInstant = OrderTimes.fromUtc(newServiceStart);
        LocalDateTime occupiedStart = OrderTimes.toUtc(OrderTimes.occupiedStart(startInstant, rules));
        LocalDateTime committedEnd = OrderTimes.toUtc(
                OrderTimes.committedEnd(startInstant, totalMinutes, rules));
        LocalDateTime effectiveEnd = committedEnd;

        if (mapper.countWindowsCovering(cleanerId, occupiedStart, committedEnd) == 0) {
            throw ApiException.of(ErrorCode.WORK_WINDOW_VIOLATION)
                    .field(FieldErrors.outOfRange("/serviceStart", "所选时间不在阿姨工作窗口内"));
        }
        if (mapper.countActiveConflictsExcluding(cleanerId, orderId, occupiedStart, effectiveEnd) > 0) {
            throw ApiException.of(ErrorCode.SLOT_CONFLICT)
                    .field(FieldErrors.conflict("/serviceStart", "所选时段已被占用"));
        }

        LocalDateTime acceptDeadline = "RESERVED".equals(row.getState())
                ? now.plusMinutes(rules.acceptWindowMinutes())
                : row.getAcceptDeadline();
        if (mapper.update(orderId, version, newServiceStart, occupiedStart, committedEnd,
                effectiveEnd, acceptDeadline, now) != 1) {
            throw new IllegalStateException("锁内改期更新影响行数异常");
        }

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction("RESCHEDULE_ORDER");
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary("oldServiceStart=" + UtcTimes.format(row.getServiceStart())
                + " newServiceStart=" + UtcTimes.format(newServiceStart));
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);

        return CommandOutcome.ok(new OrderActionView(
                String.valueOf(orderId),
                row.getState(),
                String.valueOf(version + 1),
                UtcTimes.format(newServiceStart),
                UtcTimes.format(occupiedStart),
                UtcTimes.format(committedEnd),
                UtcTimes.format(effectiveEnd),
                UtcTimes.format(acceptDeadline),
                UtcTimes.format(now)), String.valueOf(orderId));
    }

    private boolean replayVisible(long actorId, String resourceId) {
        if (resourceId == null) {
            return false;
        }
        try {
            OrderRow row = orders.find(Long.parseLong(resourceId));
            return OrderAccess.visible(row, actorId, Role.EMPLOYER);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
