package com.jingjia.server.conversation;

import com.jingjia.ai.conversation.ConversationAssistant;
import com.jingjia.ai.knowledge.Evidence;
import com.jingjia.ai.knowledge.KnowledgeIndex;
import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.identity.Role;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.catalog.PricingMode;
import com.jingjia.server.catalog.ServiceItemMapper;
import com.jingjia.server.catalog.ServiceItemRow;
import com.jingjia.server.catalog.ServiceItemTierRow;
import com.jingjia.server.catalog.ServiceItemViews;
import com.jingjia.server.catalog.ServiceTier;
import com.jingjia.server.catalog.TierPricingResolver;
import com.jingjia.server.house.HouseEntity;
import com.jingjia.server.house.HouseMapper;
import com.jingjia.server.knowledge.KnowledgeMapper;
import com.jingjia.server.knowledge.KnowledgeRow;
import com.jingjia.server.knowledge.VectorProperties;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.query.OrderQueryMapper;
import com.jingjia.server.order.quote.QuoteMapper;
import com.jingjia.server.order.quote.QuoteRow;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ConversationTools {

    private final UserMapper users;
    private final HouseMapper houses;
    private final ServiceItemMapper catalog;
    private final OrderQueryMapper orders;
    private final QuoteMapper quotes;
    private final KnowledgeMapper knowledge;
    private final KnowledgeIndex knowledgeIndex;
    private final VectorProperties vector;
    private final ObjectMapper json;

    public ConversationTools(UserMapper users, HouseMapper houses, ServiceItemMapper catalog,
                             OrderQueryMapper orders, QuoteMapper quotes,
                             KnowledgeMapper knowledge, KnowledgeIndex knowledgeIndex,
                             VectorProperties vector, ObjectMapper json) {
        this.users = users;
        this.houses = houses;
        this.catalog = catalog;
        this.orders = orders;
        this.quotes = quotes;
        this.knowledge = knowledge;
        this.knowledgeIndex = knowledgeIndex;
        this.vector = vector;
        this.json = json;
    }

    public Role role(long actor) {
        UserEntity user = users.findById(actor);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (user.getRole() != Role.EMPLOYER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
        return user.getRole();
    }

    public boolean ownHouse(long actor, String id) {
        Long number = id(id);
        return role(actor) == Role.EMPLOYER && number != null
                && houses.findOwned(number, actor) != null;
    }

    public HouseEntity house(long actor, String id) {
        Long number = id(id);
        return number == null || role(actor) != Role.EMPLOYER
                ? null : houses.findOwned(number, actor);
    }

    public boolean serviceExists(String id) {
        Long number = id(id);
        return number != null && catalog.findEnabled(number) != null;
    }

    public ConversationAssistant.ReadTools forActor(long actor, ConversationFacts facts) {
        return new ConversationAssistant.ReadTools() {
            @Override
            public String myHouses() {
                if (role(actor) != Role.EMPLOYER) {
                    return "[]";
                }
                return json.writeValueAsString(
                        houses.listByEmployer(actor, 20, 0).stream()
                                .map(ConversationTools.this::houseView)
                                .toList());
            }

            @Override
            public String serviceCatalog() {
                role(actor);
                return json.writeValueAsString(catalogView());
            }

            @Override
            public String searchKnowledge(List<String> serviceItemIds, String query) {
                role(actor);
                return json.writeValueAsString(ConversationTools.this.searchKnowledge(
                        facts.serviceItemIds(), query));
            }

            @Override
            public String orderSummary(String orderId) {
                role(actor);
                return json.writeValueAsString(ConversationTools.this.orderSummary(actor, orderId));
            }

            @Override
            public String quoteDraft(List<String> serviceItemIds) {
                role(actor);
                List<String> ids = serviceItemIds == null || serviceItemIds.isEmpty()
                        ? facts.serviceItemIds() : serviceItemIds;
                Map<String, Object> draft = draft(ids, facts.areaSqm());
                return json.writeValueAsString(draft == null
                        ? Map.of("error", "INCOMPLETE_FACTS") : draft);
            }
        };
    }

    public Map<String, Object> draft(List<String> ids, String rawArea) {
        if (ids == null || ids.isEmpty() || ids.size() > 8
                || new HashSet<>(ids).size() != ids.size()) {
            return Map.of("error", "INVALID_ARGUMENT");
        }
        BigDecimal area = null;
        if (rawArea != null && !rawArea.isBlank()) {
            try {
                area = new BigDecimal(rawArea).setScale(2, RoundingMode.HALF_UP);
            } catch (NumberFormatException e) {
                return Map.of("error", "INVALID_ARGUMENT");
            }
        }
        List<Map<String, Object>> items = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        int totalMinutes = 0;
        for (String id : ids) {
            Long number = id(id);
            ServiceItemRow row = number == null ? null : catalog.findEnabled(number);
            if (row == null) {
                return Map.of("error", "RESOURCE_NOT_FOUND");
            }
            if (row.getPricingMode() == PricingMode.AREA_TIER && area == null) {
                return Map.of("error", "AREA_REQUIRED", "missingFields", List.of("areaSqm"));
            }
            List<ServiceItemTierRow> tierRows = catalog.listTiersByItemIds(List.of(row.getId()));
            if (tierRows.isEmpty()) {
                return Map.of("error", "CATALOG_INVALID");
            }
            List<ServiceTier> tiers = tierRows.stream()
                    .sorted(Comparator.comparingInt(ServiceItemTierRow::getTierNo))
                    .map(t -> new ServiceTier(t.getTierNo(), t.getMinAreaSqm(), t.getMaxAreaSqm(),
                            t.getPrice(), t.getDurationMinutes()))
                    .toList();
            ServiceTier tier;
            try {
                tier = TierPricingResolver.resolve(row.getPricingMode(), tiers,
                        area == null ? new BigDecimal("0") : area);
            } catch (RuntimeException e) {
                return Map.of("error", "AREA_NOT_SUPPORTED", "missingFields", List.of("areaSqm"));
            }
            int quantity = 1;
            int lineMinutes = TierPricingResolver.lineMinutes(tier.durationMinutes(), quantity);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("lineKey", row.getCode());
            item.put("serviceItemId", String.valueOf(row.getId()));
            item.put("name", row.getName());
            item.put("quantity", quantity);
            item.put("unitPrice", MoneyFormat.format(tier.price()));
            item.put("lineMinutes", lineMinutes);
            items.add(item);
            totalAmount = totalAmount.add(tier.price());
            totalMinutes += lineMinutes;
            if (row.getPricingMode() == PricingMode.AREA_TIER) {
                notes.add("按 " + AreaFormat.format(area) + "㎡ 解析为 " + range(tier) + " 档");
            } else {
                notes.add("「" + row.getName() + "」为固定价项目");
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("purpose", "INITIAL");
        result.put("items", items);
        result.put("totalAmount", MoneyFormat.format(totalAmount));
        result.put("totalMinutes", totalMinutes);
        result.put("notes", String.join("；", notes));
        return result;
    }

    private static String range(ServiceTier tier) {
        String min = compact(tier.minAreaSqm());
        if (tier.maxAreaSqm() == null) {
            return min + "㎡以上";
        }
        return min + "-" + compact(tier.maxAreaSqm()) + "㎡";
    }

    private static String compact(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private List<Map<String, Object>> catalogView() {
        List<ServiceItemRow> rows = catalog.listEnabled(100, 0);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<ServiceItemTierRow>> tiers = new HashMap<>();
        List<Long> ids = rows.stream().map(ServiceItemRow::getId).toList();
        for (ServiceItemTierRow tier : catalog.listTiersByItemIds(ids)) {
            tiers.computeIfAbsent(tier.getItemId(), key -> new ArrayList<>()).add(tier);
        }
        return rows.stream()
                .map(row -> json.convertValue(
                        ServiceItemViews.from(row, tiers.getOrDefault(row.getId(), List.of())),
                        Map.class))
                .map(item -> (Map<String, Object>) item)
                .toList();
    }

    private Map<String, Object> houseView(HouseEntity house) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("houseId", String.valueOf(house.getId()));
        view.put("label", house.getLabel());
        view.put("layout", house.getLayout());
        view.put("areaSqm", house.getAreaSqm() == null
                ? null : AreaFormat.format(house.getAreaSqm()));
        view.put("address", house.getAddress());
        return view;
    }

    private Object orderSummary(long actor, String rawOrderId) {
        if (rawOrderId == null || rawOrderId.isBlank()) {
            return orders.listForActor(actor, true, null, null, null, 5, 0)
                    .stream()
                    .map(this::orderView)
                    .toList();
        }
        Long number = id(rawOrderId.strip());
        OrderRow row = number == null ? null : orders.find(number);
        if (row == null || row.getEmployerId() != actor) {
            return Map.of("error", "RESOURCE_NOT_FOUND");
        }
        return orderView(row);
    }

    private Map<String, Object> orderView(OrderRow row) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderId", String.valueOf(row.getId()));
        view.put("orderNo", row.getOrderNo());
        view.put("state", row.getState());
        view.put("serviceStart", row.getServiceStart() == null
                ? null : UtcTimes.format(row.getServiceStart()));
        view.put("cleanerId", String.valueOf(row.getCleanerId()));
        if (row.getApprovedQuoteId() != null) {
            QuoteRow quote = quotes.find(row.getId(), row.getApprovedQuoteId());
            if (quote != null && quote.getTotalAmount() != null) {
                view.put("totalAmount", MoneyFormat.format(quote.getTotalAmount()));
            }
        }
        return view;
    }

    private Map<String, Object> searchKnowledge(List<String> factServiceItemIds, String rawQuery) {
        List<String> queryIds = factServiceItemIds == null ? List.of() : factServiceItemIds;
        Map<String, Object> empty = new LinkedHashMap<>();
        empty.put("hits", List.of());
        empty.put("citations", List.of());
        if (!vector.isEnabled()) {
            empty.put("limitations", List.of("知识检索未启用"));
            return empty;
        }
        String query = rawQuery == null ? "" : rawQuery.strip();
        if (query.isEmpty()) {
            return empty;
        }
        if (query.length() > 16_000) {
            query = query.substring(0, 16_000);
        }
        List<String> codes = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        for (String id : queryIds) {
            Long number = id(id);
            if (number != null) {
                ids.add(number);
            }
        }
        if (!ids.isEmpty()) {
            for (ServiceItemRow row : catalog.findEnabledByIds(ids)) {
                codes.add(row.getCode());
            }
        }
        List<KnowledgeRow> docs = knowledge.activeForTags(codes);
        if (docs.isEmpty()) {
            return empty;
        }
        List<KnowledgeIndex.Source> sources = new ArrayList<>();
        for (KnowledgeRow doc : docs) {
            if (doc.indexPath == null || doc.indexSpace == null) {
                continue;
            }
            sources.add(new KnowledgeIndex.Source(doc.documentKey,
                    String.valueOf(doc.version), doc.title, doc.indexPath, doc.indexSpace));
        }
        if (sources.isEmpty()) {
            return empty;
        }
        try {
            KnowledgeIndex.Search search = knowledgeIndex.search(sources, query);
            List<Evidence> evidence = search.evidence().stream().limit(5).toList();
            List<Map<String, Object>> hits = new ArrayList<>();
            List<Map<String, Object>> citations = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            for (Evidence item : evidence) {
                Map<String, Object> hit = new LinkedHashMap<>();
                hit.put("documentKey", item.documentKey());
                hit.put("version", item.version());
                hit.put("title", item.title());
                hit.put("sourceLocator", item.sourceLocator());
                hit.put("text", item.text());
                hits.add(hit);
                String key = item.documentKey() + "\n" + item.version() + "\n"
                        + item.title() + "\n" + item.sourceLocator();
                if (seen.add(key)) {
                    Map<String, Object> citation = new LinkedHashMap<>();
                    citation.put("documentKey", item.documentKey());
                    citation.put("version", item.version());
                    citation.put("title", item.title());
                    citation.put("sourceLocator", item.sourceLocator());
                    citations.add(citation);
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("hits", hits);
            result.put("citations", citations);
            return result;
        } catch (RuntimeException | java.io.IOException e) {
            Map<String, Object> unavailable = new LinkedHashMap<>();
            unavailable.put("hits", List.of());
            unavailable.put("citations", List.of());
            unavailable.put("limitations", List.of("知识检索暂时不可用"));
            return unavailable;
        }
    }

    private static Long id(String id) {
        try {
            return id != null && id.matches("[1-9][0-9]{0,18}")
                    ? Long.valueOf(id) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
