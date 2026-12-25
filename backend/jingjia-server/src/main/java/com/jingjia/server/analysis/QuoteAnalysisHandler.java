package com.jingjia.server.analysis;

import com.jingjia.ai.analysis.AnalysisValidator;
import com.jingjia.ai.analysis.QuoteAnalyzer;
import com.jingjia.ai.knowledge.Evidence;
import com.jingjia.ai.knowledge.KnowledgeFiles;
import com.jingjia.ai.knowledge.KnowledgeIndex;
import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.ai.AiCallLogService;
import com.jingjia.server.ai.AiCallRow;
import com.jingjia.server.ai.BookingAiConfiguration;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.knowledge.KnowledgeMapper;
import com.jingjia.server.knowledge.KnowledgeRow;
import com.jingjia.server.knowledge.VectorProperties;
import com.jingjia.server.order.BookingItemSnapshot;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.order.quote.QuoteItemRow;
import com.jingjia.server.order.quote.QuoteMapper;
import com.jingjia.server.order.quote.QuoteRow;
import com.jingjia.server.task.JobHandler;
import com.jingjia.server.task.JobLease;
import com.jingjia.server.task.JobRow;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Component
public class QuoteAnalysisHandler implements JobHandler {

    private final QuoteMapper quotes;
    private final OrderLifecycleMapper orders;
    private final KnowledgeMapper knowledge;
    private final KnowledgeIndex index;
    private final QuoteAnalyzer analyzer;
    private final AnalysisMapper mapper;
    private final AiCallLogService callLogs;
    private final VectorProperties vectorProperties;
    private final ObjectMapper json;
    private final Environment env;

    public QuoteAnalysisHandler(QuoteMapper quotes, OrderLifecycleMapper orders,
                                KnowledgeMapper knowledge, KnowledgeIndex index,
                                QuoteAnalyzer analyzer, AnalysisMapper mapper,
                                AiCallLogService callLogs, VectorProperties vectorProperties,
                                ObjectMapper json, Environment env) {
        this.quotes = quotes;
        this.orders = orders;
        this.knowledge = knowledge;
        this.index = index;
        this.analyzer = analyzer;
        this.mapper = mapper;
        this.callLogs = callLogs;
        this.vectorProperties = vectorProperties;
        this.json = json;
        this.env = env;
    }

    @Override
    public boolean supports(String type) {
        return "QUOTE_ANALYSIS".equals(type);
    }

    @Override
    public Consumer<JobRow> prepare(JobLease lease, JobRow job) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Quote analysis requires no transaction");
        }
        JsonNode payload = json.readTree(job.payload);
        Long orderId = longValue(payload.get("orderId"), payload.get("order_id"));
        Long payloadQuoteId = longValue(payload.get("quoteId"), payload.get("quote_id"));
        long quoteId = payloadQuoteId != null ? payloadQuoteId : parseResource(job.resourceId);
        if (orderId == null) {
            throw ApiException.of(ErrorCode.JOB_NOT_RETRYABLE);
        }
        QuoteRow quote = quotes.find(orderId, quoteId);
        OrderRow order = orders.find(orderId);
        if (quote == null || order == null) {
            throw ApiException.of(ErrorCode.JOB_NOT_RETRYABLE);
        }
        List<QuoteItemRow> items = quotes.findItems(quote.getId());
        List<BookingItemSnapshot> bookingItems = bookingItems(order);
        List<String> codes = orderCodes(order, bookingItems);
        QuoteAnalyzer.Context context = context(quote, order, items, bookingItems, codes);

        long started = System.nanoTime();
        List<KnowledgeRow> activeDocs = knowledge.activeTags(codes);
        String documents = json.writeValueAsString(activeDocs.stream()
                .map(doc -> {
                    Map<String, String> version = new LinkedHashMap<>();
                    version.put("documentKey", doc.documentKey);
                    version.put("version", String.valueOf(doc.version));
                    return version;
                })
                .toList());
        try {
            List<Evidence> candidates = retrieve(activeDocs, codes, items);
            if (candidates.isEmpty()) {
                QuoteAnalyzer.Result fallback = new QuoteAnalyzer.Result(
                        List.of(),
                        List.of(vectorProperties.isEnabled()
                                ? "未检索到适用的已发布资料，无法核对报价依据"
                                : "知识检索未启用，未检索到报价核对依据"),
                        List.of(),
                        List.of("分析结果仅供参考，不构成定价依据"));
                QuoteAnalyzer.Result result = AnalysisValidator.validate(fallback, List.of());
                logCall(job, orderId, quote.getId(), context, documents, "SUCCEEDED",
                        started, "not-called", null, null, null, null, null);
                return save(job, quote, result, documents);
            }
            QuoteAnalyzer.Answer answer;
            QuoteAnalyzer.Result result;
            try {
                answer = analyzer.analyze(context, candidates);
                result = AnalysisValidator.validate(answer.result(), candidates);
            } catch (AnalysisValidator.InvalidAnalysisException
                     | IllegalArgumentException e) {
                logCall(job, orderId, quote.getId(), context, documents, "VALIDATION_FAILED",
                        started, resolveModel(null), null, null, null, null, "INVALID_ARGUMENT");
                throw ApiException.of(ErrorCode.INVALID_ARGUMENT,
                        "分析输出或引用未通过校验，须人工核对");
            } catch (RuntimeException e) {
                logCall(job, orderId, quote.getId(), context, documents, "FAILED",
                        started, resolveModel(null), null, null, null, null, "AI_UNAVAILABLE");
                throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
            }
            logCall(job, orderId, quote.getId(), context, documents, "SUCCEEDED",
                    started, resolveModel(answer.model()), answer.promptTokens(),
                    answer.completionTokens(), answer.totalTokens(), null, null);
            AnalysisRow row = row(job, quote, result, documents);
            return current -> {
                if (mapper.insert(row) != 1) {
                    throw ApiException.internal();
                }
            };
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            logCall(job, orderId, quote.getId(), context, documents, "FAILED",
                    started, resolveModel(null), null, null, null, null, "AI_UNAVAILABLE");
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
    }

    private Consumer<JobRow> save(JobRow job, QuoteRow quote,
                                  QuoteAnalyzer.Result result, String documents) {
        AnalysisRow row = row(job, quote, result, documents);
        return current -> {
            if (mapper.insert(row) != 1) {
                throw ApiException.internal();
            }
        };
    }

    private AnalysisRow row(JobRow job, QuoteRow quote,
                            QuoteAnalyzer.Result result, String documents) {
        var citationById = new LinkedHashMap<String, QuoteAnalyzer.Citation>();
        for (QuoteAnalyzer.Citation citation : result.citations()) {
            citationById.put(citation.citationId(), citation);
        }
        var citations = new ArrayList<Map<String, Object>>();
        var seenCitation = new HashSet<String>();
        var findings = new ArrayList<Map<String, Object>>();
        for (QuoteAnalyzer.Finding finding : result.findings()) {
            var findingCitations = new ArrayList<Map<String, Object>>();
            for (String id : finding.citationIds()) {
                QuoteAnalyzer.Citation citation = citationById.get(id);
                if (citation == null) {
                    continue;
                }
                Map<String, Object> view = citationView(citation);
                findingCitations.add(view);
                String key = citation.documentKey() + "\n" + citation.version() + "\n"
                        + citation.title() + "\n" + citation.sourceLocator();
                if (seenCitation.add(key)) {
                    citations.add(view);
                }
            }
            Map<String, Object> findingView = new LinkedHashMap<>();
            findingView.put("code", finding.code());
            findingView.put("severity", finding.severity());
            findingView.put("title", finding.title());
            findingView.put("detail", finding.detail());
            findingView.put("citations", findingCitations);
            findings.add(findingView);
        }
        for (QuoteAnalyzer.Citation citation : result.citations()) {
            String key = citation.documentKey() + "\n" + citation.version() + "\n"
                    + citation.title() + "\n" + citation.sourceLocator();
            if (seenCitation.add(key)) {
                citations.add(citationView(citation));
            }
        }
        AnalysisRow row = new AnalysisRow();
        row.jobId = job.id;
        row.quoteId = quote.getId();
        row.quoteVersion = quote.getVersion();
        row.contentHash = quote.getContentHash();
        row.findings = json.writeValueAsString(findings);
        row.missingEvidence = json.writeValueAsString(result.missingEvidence());
        row.citations = json.writeValueAsString(citations);
        row.limitations = json.writeValueAsString(result.limitations());
        row.documentVersions = documents;
        return row;
    }

    private static Map<String, Object> citationView(QuoteAnalyzer.Citation citation) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("documentKey", citation.documentKey());
        view.put("version", citation.version());
        view.put("title", citation.title());
        view.put("sourceLocator", citation.sourceLocator());
        return view;
    }

    private List<Evidence> retrieve(List<KnowledgeRow> activeDocs, List<String> codes,
                                    List<QuoteItemRow> items) throws Exception {
        if (!vectorProperties.isEnabled()) {
            return List.of();
        }
        List<KnowledgeIndex.Source> sources = new ArrayList<>();
        for (KnowledgeRow doc : activeDocs) {
            if (doc.indexPath == null || doc.indexSpace == null) {
                continue;
            }
            sources.add(new KnowledgeIndex.Source(doc.documentKey, String.valueOf(doc.version),
                    doc.title, doc.indexPath, doc.indexSpace));
        }
        if (sources.isEmpty()) {
            return List.of();
        }
        String query = (String.join(" ", codes) + " "
                + items.stream().map(QuoteItemRow::getNameSnapshot)
                .collect(Collectors.joining(" "))).strip();
        if (query.isEmpty()) {
            query = "保洁 报价";
        }
        if (query.length() > 16_000) {
            query = query.substring(0, 16_000);
        }
        return index.search(sources, query).evidence();
    }

    private List<BookingItemSnapshot> bookingItems(OrderRow order) {
        if (order.getBookingItemsJson() == null) {
            return List.of();
        }
        try {
            List<BookingItemSnapshot> items = json.readValue(order.getBookingItemsJson(),
                    new TypeReference<List<BookingItemSnapshot>>() {
                    });
            return items == null ? List.of() : items;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static List<String> orderCodes(OrderRow order, List<BookingItemSnapshot> items) {
        var codes = new ArrayList<String>();
        for (BookingItemSnapshot item : items) {
            if (item != null && item.code() != null && !item.code().isBlank()
                    && !codes.contains(item.code())) {
                codes.add(item.code());
            }
        }
        return codes;
    }

    private QuoteAnalyzer.Context context(QuoteRow quote, OrderRow order,
                                          List<QuoteItemRow> items,
                                          List<BookingItemSnapshot> bookingItems,
                                          List<String> codes) {
        Map<String, Object> orderView = new LinkedHashMap<>();
        orderView.put("houseLabel", order.getHouseLabelSnapshot());
        orderView.put("layout", order.getLayoutSnapshot());
        orderView.put("areaSqm", order.getAreaSqmSnapshot() == null
                ? null : AreaFormat.format(order.getAreaSqmSnapshot()));
        orderView.put("serviceCodes", codes);
        orderView.put("bookingItems", bookingItems.stream()
                .filter(item -> item != null)
                .map(item -> {
                    Map<String, Object> view = new LinkedHashMap<>();
                    view.put("code", item.code());
                    view.put("name", item.name());
                    view.put("pricingMode", item.pricingMode());
                    view.put("areaSqm", item.areaSqm());
                    view.put("unitPrice", item.unitPrice());
                    view.put("currency", item.currency());
                    view.put("quantity", item.quantity());
                    view.put("durationMinutes", item.durationMinutes());
                    view.put("lineMinutes", item.lineMinutes());
                    return view;
                })
                .toList());
        Map<String, Object> quoteView = new LinkedHashMap<>();
        quoteView.put("purpose", quote.getPurpose());
        quoteView.put("version", quote.getVersion());
        quoteView.put("currency", quote.getCurrency());
        quoteView.put("totalAmount", MoneyFormat.format(quote.getTotalAmount()));
        quoteView.put("totalMinutes", quote.getTotalMinutes());
        quoteView.put("addedMinutes", quote.getAddedMinutes());
        quoteView.put("items", items.stream()
                .map(item -> {
                    Map<String, Object> view = new LinkedHashMap<>();
                    view.put("lineKey", item.getLineKey());
                    view.put("serviceItemId", String.valueOf(item.getSourceItemId()));
                    view.put("name", item.getNameSnapshot());
                    view.put("pricingMode", item.getPricingMode());
                    view.put("areaSqm", AreaFormat.format(item.getAreaSqm()));
                    view.put("unitPrice", MoneyFormat.format(item.getUnitPrice()));
                    view.put("currency", item.getCurrency());
                    view.put("quantity", item.getQuantity());
                    view.put("durationMinutes", item.getDurationMinutes());
                    view.put("lineMinutes", item.getLineMinutes());
                    view.put("isExtra", item.isExtra());
                    return view;
                })
                .toList());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("order", orderView);
        root.put("quote", quoteView);
        return new QuoteAnalyzer.Context(
                String.valueOf(quote.getId()),
                String.valueOf(quote.getVersion()),
                quote.getContentHash(),
                String.join(",", codes),
                json.writeValueAsString(root));
    }

    private void logCall(JobRow job, long orderId, long quoteId,
                         QuoteAnalyzer.Context context, String documents,
                         String outcome, long started, String modelId,
                         Integer promptTokens, Integer completionTokens, Integer totalTokens,
                         String errorCode, String fallbackError) {
        AiCallRow row = new AiCallRow();
        row.scene = "QUOTE_ANALYSIS";
        row.actorId = job.actorId;
        row.orderId = orderId;
        row.quoteId = quoteId;
        row.inputHash = KnowledgeFiles.hash(context.quoteJson());
        row.promptVersion = "quote-analysis-v1";
        row.modelId = modelId == null || modelId.isBlank() ? resolveModel(null) : modelId;
        row.documentVersions = documents;
        row.outcome = outcome;
        row.promptTokens = validTokens(promptTokens);
        row.completionTokens = validTokens(completionTokens);
        row.totalTokens = validTokens(totalTokens);
        row.errorCode = errorCode != null ? errorCode : fallbackError;
        row.latencyMs = (int) Math.min(600_000L,
                (System.nanoTime() - started) / 1_000_000L);
        callLogs.insert(row);
    }

    private String resolveModel(String actual) {
        if (actual != null && !actual.isBlank() && actual.length() <= 128) {
            return actual;
        }
        String model = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_NAME"),
                env.getProperty("spring.ai.chat.model"),
                "deepseek-chat");
        return model == null ? "deepseek-chat" : model;
    }

    private static Integer validTokens(Integer value) {
        return value != null && value >= 0 && value <= 1_000_000 ? value : null;
    }

    private static Long parseResource(String raw) {
        try {
            return raw == null ? null : Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long longValue(JsonNode first, JsonNode second) {
        JsonNode node = first != null && !first.isNull() ? first : second;
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return node.isString() ? Long.parseLong(node.asString()) : node.asLong();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
