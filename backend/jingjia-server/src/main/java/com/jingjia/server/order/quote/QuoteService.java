package com.jingjia.server.order.quote;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.analysis.AnalysisResults;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.catalog.ServiceItemTierRow;
import com.jingjia.server.catalog.ServiceTier;
import com.jingjia.server.catalog.TierPricingResolver;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.command.RequestDigest;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.order.OrderTimes;
import com.jingjia.server.order.RulesSnapshot;
import com.jingjia.server.order.booking.CatalogItemRow;
import com.jingjia.server.order.booking.OrderMapper;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 报价提交与审批（规格 §4.6、§6.7）。 */
@Service
public class QuoteService {

    private final QuoteMapper quotes;
    private final OrderLifecycleMapper orders;
    private final OrderMapper orderMapper;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final RequestDigest requestDigest;
    private final ObjectMapper objectMapper;
    private final AnalysisResults analyses;

    public QuoteService(QuoteMapper quotes,
                        OrderLifecycleMapper orders,
                        OrderMapper orderMapper,
                        UserMapper users,
                        CommandExecutor commands,
                        RequestDigest requestDigest,
                        ObjectMapper objectMapper,
                        AnalysisResults analyses) {
        this.quotes = quotes;
        this.orders = orders;
        this.orderMapper = orderMapper;
        this.users = users;
        this.commands = commands;
        this.requestDigest = requestDigest;
        this.objectMapper = objectMapper;
        this.analyses = analyses;
    }

    public Role currentRole(long actorId, Role required) {
        return OrderAccess.requireRole(actorId, users, required);
    }

    public CommandResult submit(long actorId, String rawOrderId, JsonNode body,
                                String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        long orderId = OrderInputs.id(rawOrderId);
        QuoteInputs.Submission input = QuoteInputs.submission(body);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, Role.CLEANER);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("purpose", input.purpose());
        digestBody.put("expectedRowVersion", String.valueOf(input.expectedRowVersion()));
        digestBody.put("expectedApprovedQuoteId", nullableId(input.expectedApprovedQuoteId()));
        digestBody.put("expectedPendingQuoteId", nullableId(input.expectedPendingQuoteId()));
        List<Map<String, Object>> itemDigest = new ArrayList<>(input.items().size());
        for (QuoteInputs.Item item : input.items()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("lineKey", item.lineKey());
            row.put("serviceItemId", String.valueOf(item.serviceItemId()));
            row.put("quantity", item.quantity());
            row.put("catalogVersion", String.valueOf(item.catalogVersion()));
            itemDigest.add(row);
        }
        digestBody.put("items", itemDigest);

        return commands.execute(
                CommandSpec.of("submitQuote", "POST", "/api/v1/orders/" + orderId + "/quotes"),
                key,
                digestBody,
                requestId,
                () -> submitLocked(actorId, reference.getCleanerId(), orderId, input, requestId),
                (who, resource) -> replayVisible(who, resource));
    }

    public CommandResult confirm(long actorId, String rawOrderId, String rawQuoteId,
                                 JsonNode body, String key, String requestId) {
        return decide(actorId, rawOrderId, rawQuoteId, body, key, requestId, DecisionKind.CONFIRM);
    }

    public CommandResult reject(long actorId, String rawOrderId, String rawQuoteId,
                                JsonNode body, String key, String requestId) {
        return decide(actorId, rawOrderId, rawQuoteId, body, key, requestId, DecisionKind.REJECT);
    }

    public CommandResult withdraw(long actorId, String rawOrderId, String rawQuoteId,
                                  JsonNode body, String key, String requestId) {
        return decide(actorId, rawOrderId, rawQuoteId, body, key, requestId, DecisionKind.WITHDRAW);
    }

    private CommandResult decide(long actorId, String rawOrderId, String rawQuoteId, JsonNode body,
                                 String key, String requestId, DecisionKind kind) {
        Role required = kind == DecisionKind.WITHDRAW ? Role.CLEANER : Role.EMPLOYER;
        OrderAccess.requireRole(actorId, users, required);
        long orderId = OrderInputs.id(rawOrderId);
        long quoteId = QuoteInputs.pathId(rawQuoteId, "quoteId");
        QuoteInputs.Decision input = QuoteInputs.decision(body, kind == DecisionKind.REJECT);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, required);
        if (quotes.find(orderId, quoteId) == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("version", String.valueOf(input.version()));
        if (kind == DecisionKind.REJECT) {
            digestBody.put("reason", input.reason());
        }
        String operation = switch (kind) {
            case CONFIRM -> "confirmQuote";
            case REJECT -> "rejectQuote";
            case WITHDRAW -> "withdrawQuote";
        };
        String path = "/api/v1/orders/" + orderId + "/quotes/" + quoteId + "/" + kind.path;
        return commands.execute(
                CommandSpec.of(operation, "POST", path),
                key,
                digestBody,
                requestId,
                () -> decideLocked(actorId, reference.getCleanerId(), orderId, quoteId,
                        input, kind, requestId),
                (who, resource) -> replayVisibleQuote(who, resource, quoteId, required));
    }

    private CommandOutcome<QuoteView> submitLocked(long actorId, long cleanerId, long orderId,
                                                   QuoteInputs.Submission input, String requestId) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, Role.CLEANER);
        OrderAccess.requireRole(actorId, users, Role.CLEANER);
        if (row.getRowVersion() != input.expectedRowVersion()) {
            throw ApiException.of(ErrorCode.ORDER_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }

        if (!Objects.equals(row.getPendingQuoteId(), input.expectedPendingQuoteId())) {
            throw quoteStateConflict("/expectedPendingQuoteId", "待确认报价基线与当前不一致");
        }
        QuoteRow pending = row.getPendingQuoteId() == null
                ? null : quotes.lock(orderId, row.getPendingQuoteId());
        if (row.getPendingQuoteId() != null
                && (pending == null || !"PENDING".equals(pending.getStatus()))) {
            throw quoteStateConflict("/expectedPendingQuoteId", "当前没有可替换的待确认报价");
        }
        boolean replacing = "QUOTE_PENDING".equals(row.getState());
        boolean extra = "EXTRA".equals(input.purpose());

        if (!Objects.equals(row.getApprovedQuoteId(), input.expectedApprovedQuoteId())) {
            throw quoteStateConflict("/expectedApprovedQuoteId", "已确认报价基线与当前不一致");
        }
        if (extra) {
            if (!"SERVICING".equals(row.getState()) && !replacing) {
                throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
            }
            if (row.getApprovedQuoteId() == null) {
                throw quoteStateConflict("/expectedApprovedQuoteId", "缺少已确认报价基线");
            }
            if (replacing && (pending == null || !"EXTRA".equals(pending.getPurpose()))) {
                throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
            }
        } else {
            if (!"ARRIVED".equals(row.getState()) && !replacing) {
                throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
            }
            if (row.getApprovedQuoteId() != null) {
                throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
            }
            if (replacing && (pending == null || !"INITIAL".equals(pending.getPurpose()))) {
                throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
            }
        }

        Map<String, QuoteItemRow> baselineByKey = new LinkedHashMap<>();
        int baselineMinutes = 0;
        if (extra) {
            QuoteRow approved = quotes.lock(orderId, row.getApprovedQuoteId());
            if (approved == null || !"CONFIRMED".equals(approved.getStatus())) {
                throw quoteStateConflict("/expectedApprovedQuoteId", "已确认报价无效");
            }
            baselineMinutes = approved.getTotalMinutes();
            List<QuoteItemRow> baseItems = quotes.findItems(approved.getId());
            for (QuoteItemRow base : baseItems) {
                baselineByKey.put(base.getLineKey(), base);
            }
            Map<String, QuoteInputs.Item> requestByKey = new HashMap<>();
            for (QuoteInputs.Item item : input.items()) {
                requestByKey.put(item.lineKey(), item);
            }
            for (QuoteItemRow base : baseItems) {
                QuoteInputs.Item current = requestByKey.get(base.getLineKey());
                if (current == null) {
                    List<String> missing = baseItems.stream()
                            .map(QuoteItemRow::getLineKey)
                            .filter(key -> !requestByKey.containsKey(key))
                            .toList();
                    throw ApiException.invalid(FieldErrors.baselineMismatch(
                                    "/items/0/lineKey", "缺少已确认报价条目 " + base.getLineKey()))
                            .detail("approvedQuoteId", String.valueOf(approved.getId()))
                            .detail("missingLineKeys", missing);
                }
                String prefix = "/items/" + current.index();
                if (current.serviceItemId() != base.getSourceItemId()) {
                    throw ApiException.invalid(FieldErrors.baselineMismatch(
                            prefix + "/serviceItemId", "不得更换已确认项目"));
                }
                if (current.quantity() != base.getQuantity()) {
                    throw ApiException.invalid(FieldErrors.baselineMismatch(
                            prefix + "/quantity", "不得修改已确认数量"));
                }
            }
        }

        List<Long> itemIds = input.items().stream()
                .map(QuoteInputs.Item::serviceItemId)
                .sorted()
                .toList();
        Map<Long, CatalogItemRow> catalogById = new HashMap<>();
        for (CatalogItemRow catalog : orderMapper.findCatalogForShare(itemIds)) {
            catalogById.put(catalog.getId(), catalog);
        }
        Map<Long, List<ServiceTier>> tiersByItem = new HashMap<>();
        for (ServiceItemTierRow tierRow : orderMapper.findTiersForShare(itemIds)) {
            tiersByItem.computeIfAbsent(tierRow.getItemId(), k -> new ArrayList<>()).add(new ServiceTier(
                    tierRow.getTierNo(),
                    tierRow.getMinAreaSqm(),
                    tierRow.getMaxAreaSqm(),
                    tierRow.getPrice(),
                    tierRow.getDurationMinutes()));
        }
        BigDecimal areaSqm = AreaFormat.normalize(row.getAreaSqmSnapshot());
        String areaText = AreaFormat.format(areaSqm);
        List<QuoteItemSnapshot> items = new ArrayList<>(input.items().size());
        BigDecimal totalAmount = BigDecimal.ZERO;
        int totalMinutes = 0;
        for (QuoteInputs.Item item : input.items()) {
            String prefix = "/items/" + item.index();
            CatalogItemRow catalog = catalogById.get(item.serviceItemId());
            if (catalog == null || !catalog.isEnabled()) {
                throw ApiException.of(ErrorCode.SERVICE_ITEM_UNAVAILABLE)
                        .field(FieldErrors.notAvailable(prefix + "/serviceItemId",
                                "项目不存在或已停用"));
            }
            if (catalog.getVersion() != item.catalogVersion()) {
                throw ApiException.of(ErrorCode.CATALOG_VERSION_CONFLICT)
                        .field(FieldErrors.versionMismatch(prefix + "/catalogVersion",
                                "目录版本不一致"));
            }
            ServiceTier tier;
            try {
                tier = TierPricingResolver.resolve(catalog.getPricingMode(),
                        tiersByItem.getOrDefault(item.serviceItemId(), List.of()), areaSqm);
            } catch (RuntimeException e) {
                throw ApiException.of(ErrorCode.SERVICE_ITEM_UNAVAILABLE)
                        .field(FieldErrors.notAvailable(prefix + "/serviceItemId",
                                "项目暂不可用，无法按房屋面积匹配阶梯价"));
            }
            int lineMinutes = TierPricingResolver.lineMinutes(tier.durationMinutes(), item.quantity());
            totalMinutes = Math.addExact(totalMinutes, lineMinutes);
            totalAmount = totalAmount.add(tier.price().multiply(BigDecimal.valueOf(item.quantity())));
            boolean isExtra = extra && !baselineByKey.containsKey(item.lineKey());
            items.add(new QuoteItemSnapshot(
                    item.lineKey(),
                    String.valueOf(catalog.getId()),
                    catalog.getName(),
                    catalog.getPricingMode().name(),
                    areaText,
                    MoneyFormat.format(tier.price()),
                    catalog.getCurrency(),
                    item.quantity(),
                    tier.durationMinutes(),
                    lineMinutes,
                    isExtra));
        }
        if (totalMinutes > 10080 || totalAmount.compareTo(new BigDecimal("9999999.99")) > 0) {
            throw ApiException.invalid(FieldErrors.outOfRange("/items", "总金额或总工时超出范围"));
        }
        items.sort(Comparator.comparing(QuoteItemSnapshot::lineKey));
        int addedMinutes = extra ? Math.max(0, totalMinutes - baselineMinutes) : totalMinutes;

        RulesSnapshot rules = objectMapper.readValue(row.getRulesSnapshotJson(), RulesSnapshot.class);
        Instant committedEnd = OrderTimes.fromUtc(row.getCommittedEnd());
        Instant targetEndInstant = OrderTimes.targetEnd(
                committedEnd,
                OrderTimes.fromUtc(row.getServiceStart()),
                row.getActualStart() == null ? null : OrderTimes.fromUtc(row.getActualStart()),
                totalMinutes,
                rules);
        LocalDateTime targetEnd = OrderTimes.toUtc(targetEndInstant);
        Instant currentEffectiveEnd = OrderTimes.fromUtc(row.getEffectiveEnd());
        if (targetEndInstant.isAfter(currentEffectiveEnd)) {
            if (orderMapper.countWindowsCovering(row.getCleanerId(), row.getOccupiedStart(), targetEnd) == 0) {
                throw ApiException.of(ErrorCode.WORK_WINDOW_VIOLATION);
            }
            if (quotes.countActiveConflictsExcluding(
                    row.getCleanerId(), orderId, row.getOccupiedStart(), targetEnd) > 0) {
                throw ApiException.of(ErrorCode.SLOT_CONFLICT);
            }
        }
        LocalDateTime effectiveEnd = targetEndInstant.isAfter(currentEffectiveEnd)
                ? targetEnd : row.getEffectiveEnd();

        LocalDateTime now = orders.dbNowUtc();
        int version = row.getQuoteSeq() + 1;
        LocalDateTime expiresAt = pending != null
                ? pending.getExpiresAt()
                : now.plusMinutes(rules.quoteConfirmWindowMinutes());
        String contentHash = QuoteContentHash.compute(requestDigest, input.purpose(), items);

        QuoteRow quote = new QuoteRow();
        quote.setOrderId(orderId);
        quote.setVersion(version);
        quote.setPurpose(input.purpose());
        quote.setBaseApprovedQuoteId(extra ? row.getApprovedQuoteId() : null);
        quote.setStatus("PENDING");
        quote.setCurrency("CNY");
        quote.setTotalAmount(totalAmount.setScale(2, RoundingMode.UNNECESSARY));
        quote.setTotalMinutes(totalMinutes);
        quote.setAddedMinutes(addedMinutes);
        quote.setTargetEnd(targetEnd);
        quote.setExpiresAt(expiresAt);
        quote.setSubmittedBy(actorId);
        quote.setSubmittedAt(now);
        quote.setConfirmedBy(null);
        quote.setConfirmedAt(null);
        quote.setTerminalReason(null);
        quote.setContentHash(contentHash);
        quote.setCreatedAt(now);
        quote.setUpdatedAt(now);

        if (pending != null && quotes.supersede(pending.getId(), now) != 1) {
            throw new IllegalStateException("替换旧待确认报价影响行数异常");
        }
        if (quotes.insertQuote(quote) != 1) {
            throw new IllegalStateException("插入报价影响行数异常");
        }
        for (QuoteItemSnapshot item : items) {
            if (quotes.insertItem(quote.getId(), item, now) != 1) {
                throw new IllegalStateException("插入报价条目影响行数异常");
            }
        }
        if (quotes.updateOrderOnQuote(orderId, row.getRowVersion(), "QUOTE_PENDING",
                row.getApprovedQuoteId(), quote.getId(), effectiveEnd, version, now) != 1) {
            throw new IllegalStateException("更新订单待确认报价影响行数异常");
        }

        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(orderId);
        stateLog.setFromState(row.getState());
        stateLog.setToState("QUOTE_PENDING");
        stateLog.setAction("SUBMIT_QUOTE");
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        orders.insertStateLog(stateLog);

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction("SUBMIT_QUOTE");
        operation.setQuoteId(quote.getId());
        operation.setActorId(actorId);
        operation.setPayloadSummary(input.purpose() + " v" + version + " "
                + items.size() + "项 " + MoneyFormat.format(totalAmount) + " 待确认");
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);

        return CommandOutcome.created(
                "/api/v1/orders/" + orderId + "/quotes/" + quote.getId(),
                view(actorId, quote, List.copyOf(items)),
                String.valueOf(orderId));
    }

    private CommandOutcome<QuoteView> decideLocked(long actorId, long cleanerId, long orderId,
                                                   long quoteId, QuoteInputs.Decision input,
                                                   DecisionKind kind, String requestId) {
        Role required = kind == DecisionKind.WITHDRAW ? Role.CLEANER : Role.EMPLOYER;
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, required);
        OrderAccess.requireRole(actorId, users, required);
        QuoteRow quote = quotes.lock(orderId, quoteId);
        if (quote == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (!"PENDING".equals(quote.getStatus())) {
            if ("EXPIRED".equals(quote.getStatus())) {
                throw ApiException.of(ErrorCode.QUOTE_EXPIRED);
            }
            throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
        }
        if (quote.getVersion() != input.version()) {
            throw ApiException.of(ErrorCode.QUOTE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/version", "期望版本与当前版本不一致"));
        }
        if (row.getPendingQuoteId() == null || !row.getPendingQuoteId().equals(quoteId)) {
            throw ApiException.of(ErrorCode.QUOTE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/version", "该报价不是当前待确认版本"));
        }
        if (!"QUOTE_PENDING".equals(row.getState())) {
            throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
        }
        boolean extra = "EXTRA".equals(quote.getPurpose());
        if (extra && !Objects.equals(quote.getBaseApprovedQuoteId(), row.getApprovedQuoteId())) {
            throw ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT);
        }
        LocalDateTime now = orders.dbNowUtc();
        if (now.isAfter(quote.getExpiresAt())) {
            throw ApiException.of(ErrorCode.QUOTE_EXPIRED);
        }

        String newState;
        Long newApproved;
        LocalDateTime effectiveEnd;
        String logAction;
        String operationAction;
        String payloadSummary;
        switch (kind) {
            case CONFIRM -> {
                if (quotes.confirm(quoteId, actorId, now) != 1) {
                    throw new IllegalStateException("确认报价影响行数异常");
                }
                newState = extra ? "SERVICING" : "READY_FOR_SERVICE";
                newApproved = quoteId;
                effectiveEnd = max(row.getCommittedEnd(), quote.getTargetEnd());
                logAction = extra ? "CONFIRM_EXTRA_QUOTE" : "CONFIRM_QUOTE";
                operationAction = "CONFIRM_QUOTE";
                payloadSummary = "CONFIRM_QUOTE v" + quote.getVersion() + " "
                        + MoneyFormat.format(quote.getTotalAmount());
                quote.setStatus("CONFIRMED");
                quote.setConfirmedBy(actorId);
                quote.setConfirmedAt(now);
                quote.setTerminalReason(null);
                quote.setUpdatedAt(now);
            }
            case REJECT -> {
                if (quotes.reject(quoteId, input.reason(), now) != 1) {
                    throw new IllegalStateException("拒绝报价影响行数异常");
                }
                newState = extra ? "SERVICING" : "ARRIVED";
                newApproved = row.getApprovedQuoteId();
                effectiveEnd = max(row.getCommittedEnd(), approvedTargetEnd(row));
                logAction = "REJECT_QUOTE";
                operationAction = "REJECT_QUOTE";
                payloadSummary = "REJECT_QUOTE v" + quote.getVersion() + " " + input.reason();
                quote.setStatus("REJECTED");
                quote.setConfirmedBy(null);
                quote.setConfirmedAt(null);
                quote.setTerminalReason(input.reason());
                quote.setUpdatedAt(now);
            }
            case WITHDRAW -> {
                if (quotes.withdraw(quoteId, now) != 1) {
                    throw new IllegalStateException("撤回报价影响行数异常");
                }
                newState = extra ? "SERVICING" : "ARRIVED";
                newApproved = row.getApprovedQuoteId();
                effectiveEnd = max(row.getCommittedEnd(), approvedTargetEnd(row));
                logAction = "WITHDRAW_QUOTE";
                operationAction = "WITHDRAW_QUOTE";
                payloadSummary = "WITHDRAW_QUOTE v" + quote.getVersion();
                quote.setStatus("WITHDRAWN");
                quote.setConfirmedBy(null);
                quote.setConfirmedAt(null);
                quote.setTerminalReason("WITHDRAWN");
                quote.setUpdatedAt(now);
            }
            default -> throw new IllegalStateException("未知报价动作");
        }

        if (quotes.updateOrderOnQuote(orderId, row.getRowVersion(), newState,
                newApproved, null, effectiveEnd, row.getQuoteSeq(), now) != 1) {
            throw new IllegalStateException("更新订单报价状态影响行数异常");
        }

        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(orderId);
        stateLog.setFromState(kind == DecisionKind.CONFIRM && extra ? "SERVICING" : "QUOTE_PENDING");
        stateLog.setToState(newState);
        stateLog.setAction(logAction);
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        orders.insertStateLog(stateLog);

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction(operationAction);
        operation.setQuoteId(quoteId);
        operation.setActorId(actorId);
        operation.setPayloadSummary(payloadSummary);
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);

        return CommandOutcome.ok(
                view(actorId, quote, snapshots(quoteId)),
                String.valueOf(orderId));
    }

    private QuoteView view(long actorId, QuoteRow quote, List<QuoteItemSnapshot> items) {
        return QuoteView.from(quote, items,
                analyses.summary(actorId, quote.getOrderId(), quote));
    }

    private LocalDateTime approvedTargetEnd(OrderRow row) {
        if (row.getApprovedQuoteId() == null) {
            return row.getCommittedEnd();
        }
        QuoteRow approved = quotes.find(row.getId(), row.getApprovedQuoteId());
        return approved == null ? row.getCommittedEnd() : approved.getTargetEnd();
    }

    private List<QuoteItemSnapshot> snapshots(long quoteId) {
        List<QuoteItemSnapshot> result = new ArrayList<>();
        for (QuoteItemRow row : quotes.findItems(quoteId)) {
            result.add(new QuoteItemSnapshot(
                    row.getLineKey(),
                    String.valueOf(row.getSourceItemId()),
                    row.getNameSnapshot(),
                    row.getPricingMode(),
                    AreaFormat.format(row.getAreaSqm()),
                    MoneyFormat.format(row.getUnitPrice()),
                    row.getCurrency(),
                    row.getQuantity(),
                    row.getDurationMinutes(),
                    row.getLineMinutes(),
                    row.isExtra()));
        }
        result.sort(Comparator.comparing(QuoteItemSnapshot::lineKey));
        return List.copyOf(result);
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

    private boolean replayVisibleQuote(long actorId, String resourceId, long quoteId, Role required) {
        if (resourceId == null) {
            return false;
        }
        try {
            long orderId = Long.parseLong(resourceId);
            OrderRow row = orders.find(orderId);
            return OrderAccess.visible(row, actorId, required)
                    && quotes.find(orderId, quoteId) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static ApiException quoteStateConflict(String field, String message) {
        return ApiException.of(ErrorCode.QUOTE_STATE_CONFLICT)
                .field(FieldErrors.baselineMismatch(field, message));
    }

    private static LocalDateTime max(LocalDateTime a, LocalDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static String nullableId(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    private enum DecisionKind {
        CONFIRM("confirm"),
        REJECT("reject"),
        WITHDRAW("withdraw");

        private final String path;

        DecisionKind(String path) {
            this.path = path;
        }
    }
}
