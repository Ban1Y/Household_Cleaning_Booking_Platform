package com.jingjia.server.analysis;

import com.jingjia.server.knowledge.KnowledgeMapper;
import com.jingjia.server.knowledge.KnowledgeRow;
import com.jingjia.server.order.BookingItemSnapshot;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.order.quote.QuoteMapper;
import com.jingjia.server.order.quote.QuoteRow;
import com.jingjia.server.task.JobRow;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

@Service
public class AnalysisResults {

    private final AnalysisMapper mapper;
    private final QuoteMapper quotes;
    private final OrderLifecycleMapper orders;
    private final KnowledgeMapper knowledge;
    private final ObjectMapper json;

    public AnalysisResults(AnalysisMapper mapper, QuoteMapper quotes,
                           OrderLifecycleMapper orders, KnowledgeMapper knowledge,
                           ObjectMapper json) {
        this.mapper = mapper;
        this.quotes = quotes;
        this.orders = orders;
        this.knowledge = knowledge;
        this.json = json;
    }

    public record Summary(
            String jobId,
            String status,
            boolean resultStale,
            String staleReason,
            String contentHash,
            String analyzedAt) {
    }

    public Summary summary(long actorId, long orderId, QuoteRow quote) {
        JobRow job = mapper.latest(actorId, String.valueOf(quote.getId()));
        if (job == null) {
            return null;
        }
        AnalysisRow result = mapper.result(job.id);
        String reason = stale(job, result);
        return new Summary(
                String.valueOf(job.id),
                job.status,
                reason != null,
                reason,
                payloadString(job, "contentHash", "content_hash"),
                result == null ? null : UtcTimes.format(result.analyzedAt));
    }

    public String stale(JobRow job, AnalysisRow result) {
        if (job == null || job.payload == null) {
            return "NO_LONGER_CURRENT";
        }
        JsonNode payload = json.readTree(job.payload);
        Long orderId = longValue(payload.get("orderId"), payload.get("order_id"));
        Long quoteId = longValue(payload.get("quoteId"), payload.get("quote_id"));
        if (quoteId == null && job.resourceId != null) {
            try {
                quoteId = Long.parseLong(job.resourceId);
            } catch (NumberFormatException ignored) {
                quoteId = null;
            }
        }
        if (orderId == null || quoteId == null) {
            return "NO_LONGER_CURRENT";
        }
        QuoteRow quote = quotes.find(orderId, quoteId);
        OrderRow order = orders.find(orderId);
        if (quote == null || order == null) {
            return "NO_LONGER_CURRENT";
        }
        String payloadHash = payloadString(job, "contentHash", "content_hash");
        if (!Objects.equals(quote.getContentHash(), payloadHash)) {
            return "CONTENT_CHANGED";
        }
        if ("SUPERSEDED".equals(quote.getStatus())) {
            return "SUPERSEDED";
        }
        if (!Objects.equals(order.getPendingQuoteId(), quote.getId())
                && !Objects.equals(order.getApprovedQuoteId(), quote.getId())) {
            return "NO_LONGER_CURRENT";
        }
        if (result != null && result.documentVersions != null) {
            Map<String, String> original = snapshot(result.documentVersions);
            Map<String, String> current = activeVersions(codes(order));
            if (!original.equals(current)) {
                return "EVIDENCE_VERSION_CHANGED";
            }
        }
        return null;
    }

    public Map<String, Object> result(AnalysisRow row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kind", "QUOTE_ANALYSIS");
        result.put("quoteId", String.valueOf(row.quoteId));
        result.put("version", String.valueOf(row.quoteVersion));
        result.put("contentHash", row.contentHash);
        result.put("findings", json.readTree(row.findings));
        result.put("missingEvidence", json.readTree(row.missingEvidence));
        result.put("citations", json.readTree(row.citations));
        result.put("limitations", json.readTree(row.limitations));
        return result;
    }

    public List<String> codes(OrderRow order) {
        List<String> codes = new ArrayList<>();
        if (order == null || order.getBookingItemsJson() == null) {
            return codes;
        }
        try {
            List<BookingItemSnapshot> items = json.readValue(order.getBookingItemsJson(),
                    new TypeReference<List<BookingItemSnapshot>>() {
                    });
            for (BookingItemSnapshot item : items) {
                if (item != null && item.code() != null && !item.code().isBlank()
                        && !codes.contains(item.code())) {
                    codes.add(item.code());
                }
            }
        } catch (RuntimeException ignored) {
            // 忽略损坏的订单条目快照，按无项目标签处理
        }
        return codes;
    }

    public Map<String, String> activeVersions(List<String> codes) {
        Map<String, String> versions = new TreeMap<>();
        for (KnowledgeRow doc : knowledge.activeTags(codes)) {
            versions.put(doc.documentKey, String.valueOf(doc.version));
        }
        return versions;
    }

    public Map<String, String> snapshot(String raw) {
        Map<String, String> versions = new TreeMap<>();
        JsonNode node = json.readTree(raw);
        if (node.isArray()) {
            for (JsonNode item : node) {
                String key = item.path("documentKey").asString(null);
                String version = item.path("version").asString(null);
                if (key != null && version != null) {
                    versions.put(key, version);
                }
            }
        } else if (node.isObject()) {
            for (String key : node.propertyNames()) {
                JsonNode version = node.path(key);
                if (version.isString()) {
                    versions.put(key, version.asString());
                } else if (version.isNumber()) {
                    versions.put(key, version.asString());
                }
            }
        }
        return versions;
    }

    public static String payloadString(JobRow job, String camel, String snake) {
        try {
            JsonNode payload = JsonMapperHolder.MAPPER.readTree(job.payload);
            JsonNode node = payload.get(camel);
            if (node == null || node.isNull()) {
                node = payload.get(snake);
            }
            return node == null || node.isNull() ? null : node.asString(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Long longValue(JsonNode first, JsonNode second) {
        JsonNode node = first != null && !first.isNull() ? first : second;
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            if (node.isString()) {
                return Long.parseLong(node.asString());
            }
            return node.asLong();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 仅用于静态 payload 读取；不依赖 Spring 容器。 */
    private static final class JsonMapperHolder {
        static final ObjectMapper MAPPER = tools.jackson.databind.json.JsonMapper.builder().build();
    }
}
