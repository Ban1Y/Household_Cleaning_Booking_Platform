package com.jingjia.server.order.query;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.order.BookingItemSnapshot;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderState;
import com.jingjia.server.order.OrderTimes;
import com.jingjia.server.order.RulesSnapshot;
import com.jingjia.server.order.exception.ExceptionView;
import com.jingjia.server.order.quote.QuoteItemRow;
import com.jingjia.server.order.quote.QuoteItemSnapshot;
import com.jingjia.server.review.ReviewRow;
import com.jingjia.server.review.ReviewView;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class OrderQueryService {

    private static final Set<String> ALLOWED_PARAMS = Set.of("page", "pageSize", "state", "from", "to");
    private static final Set<String> ADMIN_ALLOWED_PARAMS = Set.of("page", "pageSize");

    private final OrderQueryMapper mapper;
    private final UserMapper users;
    private final ObjectMapper objectMapper;
    private final AdminAccess adminAccess;

    public OrderQueryService(OrderQueryMapper mapper, UserMapper users,
                             ObjectMapper objectMapper, AdminAccess adminAccess) {
        this.mapper = mapper;
        this.users = users;
        this.objectMapper = objectMapper;
        this.adminAccess = adminAccess;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderListResult list(long actorId, MultiValueMap<String, String> query) {
        Role role = OrderAccess.requireClientRole(actorId, users);
        Filter filter = parseFilter(query);
        boolean employer = role == Role.EMPLOYER;
        List<OrderSummary> items = mapper.listForActor(
                        actorId, employer, filter.states(), filter.startFrom(), filter.endExclusive(),
                        filter.pageSize(), (filter.page() - 1) * filter.pageSize()).stream()
                .map(OrderQueryService::summary)
                .toList();
        long total = mapper.countForActor(actorId, employer, filter.states(),
                filter.startFrom(), filter.endExclusive());
        return new OrderListResult(items, filter.page(), filter.pageSize(), total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderDetail detail(long actorId, String rawOrderId) {
        Role role = OrderAccess.requireClientRole(actorId, users);
        long orderId = OrderInputs.id(rawOrderId);
        OrderRow row = mapper.find(orderId);
        OrderAccess.requireVisible(row, actorId, role);
        return detailView(row);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderListResult adminList(long actorId, MultiValueMap<String, String> query) {
        adminAccess.require(actorId);
        int[] paging = parseAdminPaging(query);
        List<OrderSummary> items = mapper
                .listAll(paging[1], (paging[0] - 1) * paging[1]).stream()
                .map(OrderQueryService::summary)
                .toList();
        long total = mapper.countAll();
        return new OrderListResult(items, paging[0], paging[1], total);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderDetail adminDetail(long actorId, String rawOrderId) {
        adminAccess.require(actorId);
        long orderId = OrderInputs.id(rawOrderId);
        OrderRow row = mapper.find(orderId);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return detailView(row).redacted();
    }

    // ------------------------------------------------------------------ 组装

    private OrderDetail detailView(OrderRow row) {
        Long approvedQuoteId = row.getApprovedQuoteId();
        String approvedQuoteVersion = null;
        List<QuoteItemSnapshot> approvedItems = List.of();
        if (approvedQuoteId != null) {
            Integer version = mapper.findQuoteVersion(approvedQuoteId, row.getId());
            approvedQuoteVersion = version == null ? null : String.valueOf(version);
            approvedItems = mapper.findQuoteItems(approvedQuoteId).stream()
                    .map(OrderQueryService::quoteItemSnapshot)
                    .toList();
        }
        List<BookingItemSnapshot> bookingItems = objectMapper.readValue(
                row.getBookingItemsJson(), new TypeReference<List<BookingItemSnapshot>>() {
                });
        RulesSnapshot rulesSnapshot = objectMapper.readValue(
                row.getRulesSnapshotJson(), RulesSnapshot.class);

        ReviewRow reviewRow = mapper.findReview(row.getId());
        ReviewView review = reviewRow == null ? null : ReviewView.from(reviewRow, objectMapper);

        return new OrderDetail(
                String.valueOf(row.getId()),
                row.getOrderNo(),
                row.getState(),
                String.valueOf(row.getRowVersion()),
                String.valueOf(row.getEmployerId()),
                String.valueOf(row.getHouseId()),
                String.valueOf(row.getCleanerId()),
                UtcTimes.format(row.getServiceStart()),
                UtcTimes.format(row.getOccupiedStart()),
                UtcTimes.format(row.getCommittedEnd()),
                UtcTimes.format(row.getEffectiveEnd()),
                nullableId(approvedQuoteId),
                approvedQuoteVersion,
                approvedItems,
                nullableId(row.getPendingQuoteId()),
                UtcTimes.format(row.getAcceptDeadline()),
                row.getAddressSnapshot(),
                row.getHouseLabelSnapshot(),
                row.getLayoutSnapshot(),
                AreaFormat.format(row.getAreaSqmSnapshot()),
                bookingItems,
                rulesSnapshot,
                UtcTimes.format(row.getActualStart()),
                UtcTimes.format(row.getActualFinish()),
                row.getServiceResult(),
                review,
                mapper.findOperations(row.getId()).stream().map(OrderOperationView::from).toList(),
                mapper.findStateLogs(row.getId()).stream().map(OrderStateLogView::from).toList(),
                mapper.findExceptions(row.getId()).stream().map(ExceptionView::from).toList(),
                UtcTimes.format(row.getCreatedAt()),
                UtcTimes.format(row.getUpdatedAt()));
    }

    private static OrderSummary summary(OrderRow row) {
        return new OrderSummary(
                String.valueOf(row.getId()),
                row.getOrderNo(),
                row.getState(),
                String.valueOf(row.getRowVersion()),
                String.valueOf(row.getEmployerId()),
                String.valueOf(row.getHouseId()),
                String.valueOf(row.getCleanerId()),
                UtcTimes.format(row.getServiceStart()),
                UtcTimes.format(row.getCommittedEnd()),
                UtcTimes.format(row.getEffectiveEnd()),
                nullableId(row.getApprovedQuoteId()),
                nullableId(row.getPendingQuoteId()),
                UtcTimes.format(row.getAcceptDeadline()),
                UtcTimes.format(row.getCreatedAt()),
                UtcTimes.format(row.getUpdatedAt()));
    }

    private static QuoteItemSnapshot quoteItemSnapshot(QuoteItemRow row) {
        return new QuoteItemSnapshot(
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
                row.isExtra());
    }

    private static String nullableId(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    // ------------------------------------------------------------------ 查询参数

    private static Filter parseFilter(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!ALLOWED_PARAMS.contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "本接口不接受该筛选字段或重复参数"));
            }
        }
        int page = parsePaging(query.getFirst("page"), "page", 1, 10000);
        int pageSize = parsePaging(query.getFirst("pageSize"), "pageSize", 20, 100);
        List<String> states = parseStates(query.getFirst("state"));
        DateRange range = parseDateRange(query.getFirst("from"), query.getFirst("to"));
        return new Filter(page, pageSize, states, range.startFrom(), range.endExclusive());
    }

    private static int[] parseAdminPaging(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!ADMIN_ALLOWED_PARAMS.contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "本接口不接受该查询参数或重复参数"));
            }
        }
        return new int[]{
                parsePaging(query.getFirst("page"), "page", 1, 10000),
                parsePaging(query.getFirst("pageSize"), "pageSize", 20, 100)};
    }

    private static int parsePaging(String raw, String field, int fallback, int max) {
        if (raw == null) {
            return fallback;
        }
        if (!raw.matches("[1-9][0-9]{0,8}")) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "分页参数超出范围"));
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "分页参数超出范围"));
        }
        if (value > max) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "分页参数超出范围"));
        }
        return value;
    }

    private static List<String> parseStates(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.isEmpty()) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/state", "必须为逗号分隔的有效订单状态"));
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String part : raw.split(",", -1)) {
            if (!OrderState.isValid(part)) {
                throw ApiException.invalid(FieldErrors.invalidFormat(
                        "/state", "必须为逗号分隔的有效订单状态"));
            }
            unique.add(part);
        }
        if (unique.isEmpty() || unique.size() > 10) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/state", "去重后必须为 1—10 个订单状态"));
        }
        return List.copyOf(unique);
    }

    private static DateRange parseDateRange(String rawFrom, String rawTo) {
        if ((rawFrom == null) != (rawTo == null)) {
            String missing = rawFrom == null ? "/from" : "/to";
            throw ApiException.invalid(FieldErrors.required(missing, "from 与 to 必须同时提供"));
        }
        if (rawFrom == null) {
            return new DateRange(null, null);
        }
        LocalDate from = parseDate(rawFrom, "from");
        LocalDate to = parseDate(rawTo, "to");
        if (from.isAfter(to)) {
            throw ApiException.invalid(FieldErrors.outOfRange("/to", "from 必须不晚于 to"));
        }
        if (ChronoUnit.DAYS.between(from, to) > 31) {
            throw ApiException.invalid(FieldErrors.outOfRange("/to", "日期跨度不能超过31天"));
        }
        LocalDateTime startFrom = from.atStartOfDay(OrderTimes.serviceZone())
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        LocalDateTime endExclusive = to.plusDays(1).atStartOfDay(OrderTimes.serviceZone())
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
        return new DateRange(startFrom, endExclusive);
    }

    private static LocalDate parseDate(String raw, String field) {
        String path = "/" + field;
        if (!raw.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    path, "必须为 YYYY-MM-DD 格式的日期"));
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeException e) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    path, "必须为真实存在的 YYYY-MM-DD 日期"));
        }
    }

    private record Filter(int page, int pageSize, List<String> states,
                          LocalDateTime startFrom, LocalDateTime endExclusive) {
    }

    private record DateRange(LocalDateTime startFrom, LocalDateTime endExclusive) {
    }
}
