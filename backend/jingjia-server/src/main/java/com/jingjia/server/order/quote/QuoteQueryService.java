package com.jingjia.server.order.quote;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.analysis.AnalysisResults;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.user.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** 报价列表查询（规格 §6.7.1）。 */
@Service
public class QuoteQueryService {

    private static final Set<String> ALLOWED_PARAMS = Set.of("page", "pageSize");

    private final QuoteMapper quotes;
    private final OrderLifecycleMapper orders;
    private final UserMapper users;
    private final AdminAccess adminAccess;
    private final AnalysisResults analyses;

    public QuoteQueryService(QuoteMapper quotes, OrderLifecycleMapper orders,
                             UserMapper users, AdminAccess adminAccess,
                             AnalysisResults analyses) {
        this.quotes = quotes;
        this.orders = orders;
        this.users = users;
        this.adminAccess = adminAccess;
        this.analyses = analyses;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public QuoteListResult list(long actorId, String rawOrderId, MultiValueMap<String, String> query) {
        Role role = OrderAccess.requireClientRole(actorId, users);
        long orderId = OrderInputs.id(rawOrderId);
        OrderRow order = orders.find(orderId);
        OrderAccess.requireVisible(order, actorId, role);
        int[] paging = parsePaging(query);
        return page(actorId, orderId, paging[0], paging[1], true);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public QuoteListResult adminList(long actorId, String rawOrderId, MultiValueMap<String, String> query) {
        adminAccess.require(actorId);
        long orderId = OrderInputs.id(rawOrderId);
        if (orders.find(orderId) == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        int[] paging = parsePaging(query);
        return page(0L, orderId, paging[0], paging[1], false);
    }

    private QuoteListResult page(long actorId, long orderId, int page, int pageSize,
                                 boolean includeAnalysis) {
        List<QuoteView> items = new ArrayList<>();
        for (QuoteRow row : quotes.list(orderId, pageSize, (page - 1) * pageSize)) {
            Object analysis = includeAnalysis
                    ? analyses.summary(actorId, orderId, row) : null;
            items.add(QuoteView.from(row, snapshots(row.getId()), analysis));
        }
        long total = quotes.count(orderId);
        return new QuoteListResult(items, page, pageSize, total);
    }

    private static int[] parsePaging(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            if (!ALLOWED_PARAMS.contains(entry.getKey()) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + entry.getKey(), "本接口不接受该查询参数或重复参数"));
            }
        }
        return new int[]{
                parsePaging(query.getFirst("page"), "page", 1, 10000),
                parsePaging(query.getFirst("pageSize"), "pageSize", 20, 100)};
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
}
