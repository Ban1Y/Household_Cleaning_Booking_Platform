package com.jingjia.server.order.booking;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.catalog.ServiceItemTierRow;
import com.jingjia.server.catalog.ServiceTier;
import com.jingjia.server.catalog.TierPricingResolver;
import com.jingjia.server.cleaner.CleanerAccountRow;
import com.jingjia.server.cleaner.CleanerQualificationGate;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.house.HouseEntity;
import com.jingjia.server.house.HouseMapper;
import com.jingjia.server.order.BookingItemSnapshot;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderNo;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderState;
import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.order.OrderTimes;
import com.jingjia.server.order.RulesSnapshot;
import com.jingjia.server.order.query.OrderDetail;
import com.jingjia.server.order.query.OrderOperationView;
import com.jingjia.server.order.query.OrderStateLogView;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {

    private static final String CREATE_LOG_ACTION = "CREATE_ORDER";

    private final OrderMapper mapper;
    private final HouseMapper houses;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final ObjectMapper objectMapper;
    private final java.time.Clock clock;

    public OrderService(OrderMapper mapper,
                        HouseMapper houses,
                        UserMapper users,
                        CommandExecutor commands,
                        ObjectMapper objectMapper,
                        java.time.Clock clock) {
        this.mapper = mapper;
        this.houses = houses;
        this.users = users;
        this.commands = commands;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public CommandResult create(long actorId, JsonNode body, String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
        CreateOrderInputs.Input input = CreateOrderInputs.parse(body);
        if (houses.findOwned(input.houseId(), actorId) == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return commands.execute(
                CommandSpec.of("createOrder", "POST", "/api/v1/orders"),
                key,
                body,
                requestId,
                () -> createInLock(actorId, input, body, requestId),
                this::isOwnedBy);
    }

    private CommandOutcome<OrderDetail> createInLock(long actorId, CreateOrderInputs.Input input,
                                                     JsonNode rawBody, String requestId) {
        HouseEntity house = houses.findOwned(input.houseId(), actorId);
        if (house == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        CleanerAccountRow cleaner = mapper.lockCleaner(input.cleanerId());
        LocalDate today = LocalDate.now(clock.withZone(OrderTimes.serviceZone()));
        if (cleaner == null || !CleanerQualificationGate.isQualified(cleaner, today)) {
            throw ApiException.of(ErrorCode.CLEANER_NOT_QUALIFIED,
                            "该阿姨当前不可预约（未启用或资质未通过）")
                    .field(FieldErrors.notAvailable("/cleanerId",
                            "该阿姨当前不可预约（未启用或资质未通过）"));
        }
        if (input.aiParseId() != null
                && mapper.findOwnedBookingParse(input.aiParseId(), actorId) == null) {
            throw ApiException.invalid(FieldErrors.notAvailable(
                    "/aiParseId", "草稿解析记录不存在或不可关联"));
        }

        BigDecimal areaSqm = AreaFormat.normalize(house.getAreaSqm());
        String areaText = AreaFormat.format(areaSqm);
        List<BookingItemSnapshot> snapshots = resolveBookingItems(input.items(), areaSqm, areaText);
        int totalMinutes = 0;
        for (BookingItemSnapshot snapshot : snapshots) {
            totalMinutes = Math.addExact(totalMinutes, snapshot.lineMinutes());
        }

        int commuteMinutes = cleaner.getCommuteMinutes() == null
                ? RulesSnapshot.DEFAULT.commuteMinutes()
                : cleaner.getCommuteMinutes();
        RulesSnapshot rules = RulesSnapshot.forCommute(commuteMinutes);
        Instant serviceStartInstant = input.serviceStart();
        LocalDateTime serviceStart = OrderTimes.toUtc(serviceStartInstant);
        LocalDateTime occupiedStart = OrderTimes.toUtc(
                OrderTimes.occupiedStart(serviceStartInstant, rules));
        LocalDateTime committedEnd = OrderTimes.toUtc(
                OrderTimes.committedEnd(serviceStartInstant, totalMinutes, rules));
        LocalDateTime effectiveEnd = committedEnd;

        LocalDateTime now = mapper.dbNowUtc();
        if (!serviceStart.isAfter(now)) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/serviceStart", "serviceStart 必须晚于当前时间"));
        }
        if (mapper.countWindowsCovering(input.cleanerId(), occupiedStart, committedEnd) == 0) {
            throw ApiException.of(ErrorCode.WORK_WINDOW_VIOLATION)
                    .field(FieldErrors.outOfRange("/serviceStart", "所选时间不在阿姨工作窗口内"));
        }
        if (mapper.countActiveConflicts(input.cleanerId(), occupiedStart, committedEnd) > 0) {
            throw ApiException.of(ErrorCode.SLOT_CONFLICT)
                    .field(FieldErrors.conflict("/serviceStart", "所选时段已被占用"));
        }

        LocalDateTime acceptDeadline = now.plusMinutes(rules.acceptWindowMinutes());
        OrderRow row = new OrderRow();
        row.setOrderNo(UUID.randomUUID().toString().replace("-", ""));
        row.setEmployerId(actorId);
        row.setHouseId(input.houseId());
        row.setCleanerId(input.cleanerId());
        row.setState(OrderState.RESERVED.name());
        row.setRowVersion(1);
        row.setServiceStart(serviceStart);
        row.setOccupiedStart(occupiedStart);
        row.setCommittedEnd(committedEnd);
        row.setEffectiveEnd(effectiveEnd);
        row.setReservationActive(true);
        row.setPendingQuoteId(null);
        row.setApprovedQuoteId(null);
        row.setQuoteSeq(0);
        row.setAcceptDeadline(acceptDeadline);
        row.setBookingItemsJson(objectMapper.writeValueAsString(snapshots));
        row.setRulesSnapshotJson(objectMapper.writeValueAsString(rules));
        row.setRawInput(objectMapper.writeValueAsString(rawBody));
        row.setAddressSnapshot(input.address());
        row.setHouseLabelSnapshot(house.getLabel());
        row.setLayoutSnapshot(house.getLayout());
        row.setAreaSqmSnapshot(areaSqm);
        row.setAiParseId(input.aiParseId());
        row.setActualStart(null);
        row.setActualFinish(null);
        row.setServiceResult(null);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        mapper.insertOrder(row);

        String orderNo = OrderNo.generate(serviceStartInstant, row.getId());
        mapper.updateOrderNo(row.getId(), orderNo);
        row.setOrderNo(orderNo);

        OrderStateLogRow stateLog = new OrderStateLogRow();
        stateLog.setOrderId(row.getId());
        stateLog.setFromState(null);
        stateLog.setToState(OrderState.RESERVED.name());
        stateLog.setAction(CREATE_LOG_ACTION);
        stateLog.setActorId(actorId);
        stateLog.setRequestId(requestId);
        stateLog.setCreatedAt(now);
        mapper.insertStateLog(stateLog);

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(row.getId());
        operation.setAction(CREATE_LOG_ACTION);
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary("CREATE_ORDER " + orderNo + " items=" + snapshots.size());
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        mapper.insertOperation(operation);

        OrderDetail detail = new OrderDetail(
                String.valueOf(row.getId()),
                orderNo,
                OrderState.RESERVED.name(),
                "1",
                String.valueOf(actorId),
                String.valueOf(input.houseId()),
                String.valueOf(input.cleanerId()),
                UtcTimes.format(serviceStart),
                UtcTimes.format(occupiedStart),
                UtcTimes.format(committedEnd),
                UtcTimes.format(effectiveEnd),
                null,
                null,
                List.of(),
                null,
                UtcTimes.format(acceptDeadline),
                input.address(),
                house.getLabel(),
                house.getLayout(),
                areaText,
                snapshots,
                rules,
                null,
                null,
                null,
                null,
                List.of(OrderOperationView.from(operation)),
                List.of(OrderStateLogView.from(stateLog)),
                List.of(),
                UtcTimes.format(now),
                UtcTimes.format(now));
        return CommandOutcome.created("/api/v1/orders/" + row.getId(), detail,
                String.valueOf(row.getId()));
    }

    private List<BookingItemSnapshot> resolveBookingItems(List<CreateOrderInputs.Item> items,
                                                          BigDecimal areaSqm, String areaText) {
        List<Long> itemIds = items.stream().map(CreateOrderInputs.Item::serviceItemId).toList();
        Map<Long, CatalogItemRow> catalogById = new HashMap<>();
        for (CatalogItemRow row : mapper.findCatalogForShare(itemIds)) {
            catalogById.put(row.getId(), row);
        }
        Map<Long, List<ServiceTier>> tiersByItem = new HashMap<>();
        for (ServiceItemTierRow tierRow : mapper.findTiersForShare(itemIds)) {
            tiersByItem.computeIfAbsent(tierRow.getItemId(), k -> new ArrayList<>()).add(new ServiceTier(
                    tierRow.getTierNo(),
                    tierRow.getMinAreaSqm(),
                    tierRow.getMaxAreaSqm(),
                    tierRow.getPrice(),
                    tierRow.getDurationMinutes()));
        }
        List<BookingItemSnapshot> snapshots = new ArrayList<>(items.size());
        for (CreateOrderInputs.Item item : items) {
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
            snapshots.add(new BookingItemSnapshot(
                    String.valueOf(catalog.getId()),
                    catalog.getCode(),
                    catalog.getName(),
                    catalog.getPricingMode().name(),
                    areaText,
                    MoneyFormat.format(tier.price()),
                    catalog.getCurrency(),
                    item.quantity(),
                    tier.durationMinutes(),
                    lineMinutes,
                    String.valueOf(item.catalogVersion())));
        }
        snapshots.sort(Comparator.comparingLong(s -> Long.parseLong(s.serviceItemId())));
        return List.copyOf(snapshots);
    }

    private boolean isOwnedBy(long actorId, String resourceId) {
        if (resourceId == null) {
            return false;
        }
        try {
            return mapper.countForEmployer(Long.parseLong(resourceId), actorId) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
