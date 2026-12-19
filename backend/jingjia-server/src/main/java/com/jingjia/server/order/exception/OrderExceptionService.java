package com.jingjia.server.order.exception;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.order.OrderTimes;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.InputValues;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/** 运营异常列表查询（规格 §6.11.5）。 */
@Service
public class OrderExceptionService {

    private static final Set<String> ALLOWED_PARAMS = Set.of(
            "page", "pageSize", "orderId", "resolved", "type", "from", "to");
    private static final Set<String> ALLOWED_TYPES = Set.of(
            OrderExceptionWriter.DEFERRAL_SLOT_CONFLICT, OrderExceptionWriter.OVER_PLAN_COMPLETION);

    private final OrderExceptionMapper mapper;
    private final AdminAccess adminAccess;

    public OrderExceptionService(OrderExceptionMapper mapper, AdminAccess adminAccess) {
        this.mapper = mapper;
        this.adminAccess = adminAccess;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderExceptionListResult list(long actorId, MultiValueMap<String, String> query) {
        adminAccess.require(actorId);
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!ALLOWED_PARAMS.contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "未知或重复查询参数"));
            }
        }
        int page = parsePaging(query.getFirst("page"), "page", 1, 10000);
        int pageSize = parsePaging(query.getFirst("pageSize"), "pageSize", 20, 100);
        Long orderId = query.containsKey("orderId")
                ? InputValues.id(query.getFirst("orderId"), "orderId") : null;
        Boolean resolved = parseBoolean(query.getFirst("resolved"));
        String type = parseType(query.getFirst("type"));
        DateRange range = parseRange(query.getFirst("from"), query.getFirst("to"));

        var rows = mapper.list(orderId, resolved, type, range.startFrom(), range.endExclusive(),
                pageSize, (page - 1) * pageSize);
        long total = mapper.count(orderId, resolved, type, range.startFrom(), range.endExclusive());
        return new OrderExceptionListResult(
                rows.stream().map(ExceptionView::from).toList(), page, pageSize, total);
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

    private static Boolean parseBoolean(String raw) {
        if (raw == null) {
            return null;
        }
        if (!"true".equals(raw) && !"false".equals(raw)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/resolved", "必须为 true 或 false"));
        }
        return Boolean.valueOf(raw);
    }

    private static String parseType(String raw) {
        if (raw == null) {
            return null;
        }
        if (!ALLOWED_TYPES.contains(raw)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/type", "必须为 DEFERRAL_SLOT_CONFLICT 或 OVER_PLAN_COMPLETION"));
        }
        return raw;
    }

    private static DateRange parseRange(String rawFrom, String rawTo) {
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

    private record DateRange(LocalDateTime startFrom, LocalDateTime endExclusive) {
    }
}
