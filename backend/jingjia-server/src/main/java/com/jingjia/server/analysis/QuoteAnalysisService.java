package com.jingjia.server.analysis;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.ai.BookingAiProperties;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.order.quote.QuoteMapper;
import com.jingjia.server.order.quote.QuoteRow;
import com.jingjia.server.task.JobService;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service
public class QuoteAnalysisService {

    private static final Set<String> BODY_FIELDS = Set.of("quoteId", "version", "contentHash");
    private static final String OPERATION = "submitQuoteAnalysis";

    private final QuoteMapper quotes;
    private final OrderLifecycleMapper orders;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final JobService jobs;
    private final ObjectMapper json;
    private final BookingAiProperties properties;

    public QuoteAnalysisService(QuoteMapper quotes, OrderLifecycleMapper orders,
                                UserMapper users, CommandExecutor commands, JobService jobs,
                                ObjectMapper json, BookingAiProperties properties) {
        this.quotes = quotes;
        this.orders = orders;
        this.users = users;
        this.commands = commands;
        this.jobs = jobs;
        this.json = json;
        this.properties = properties;
    }

    public CommandResult submit(long actorId, String rawOrderId, JsonNode body,
                                String rawKey, String requestId) {
        Role role = OrderAccess.requireClientRole(actorId, users);
        if (!properties.getQuote().isEnabled()) {
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
        long orderId = OrderInputs.id(rawOrderId);
        Input input = parseBody(body);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, role);
        QuoteRow quote = quotes.find(orderId, input.quoteId());
        if (quote == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        validateQuote(quote, input);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("quoteId", String.valueOf(input.quoteId()));
        digestBody.put("version", String.valueOf(input.version()));
        digestBody.put("contentHash", input.contentHash());
        String path = "/api/v1/orders/" + orderId + "/quote-analysis";
        return commands.execute(
                CommandSpec.of(OPERATION, "POST", path),
                rawKey,
                digestBody,
                requestId,
                () -> enqueue(actorId, orderId, input),
                (who, resource) -> visible(who, resource));
    }

    private CommandOutcome<Map<String, Object>> enqueue(long actorId, long orderId, Input input) {
        Role role = OrderAccess.requireClientRole(actorId, users);
        OrderRow order = orders.find(orderId);
        OrderAccess.requireVisible(order, actorId, role);
        QuoteRow quote = quotes.find(orderId, input.quoteId());
        if (quote == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        validateQuote(quote, input);
        String businessKey = "QUOTE_ANALYSIS:" + actorId + ":" + input.quoteId()
                + ":" + input.version() + ":" + input.contentHash();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", String.valueOf(orderId));
        payload.put("quoteId", String.valueOf(input.quoteId()));
        payload.put("quoteVersion", input.version());
        payload.put("contentHash", input.contentHash());
        payload.put("actorId", String.valueOf(actorId));
        long jobId = jobs.enqueue("QUOTE_ANALYSIS", businessKey, actorId,
                String.valueOf(input.quoteId()), json.writeValueAsString(payload));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("jobId", String.valueOf(jobId));
        data.put("type", "QUOTE_ANALYSIS");
        data.put("status", "PENDING");
        data.put("quoteId", String.valueOf(input.quoteId()));
        data.put("version", String.valueOf(input.version()));
        data.put("contentHash", input.contentHash());
        data.put("acceptedAt", UtcTimes.format(Instant.now()));
        return new CommandOutcome<>(202, "/api/v1/jobs/" + jobId, data, String.valueOf(orderId));
    }

    private boolean visible(long actorId, String resource) {
        if (resource == null) {
            return false;
        }
        long orderId;
        try {
            orderId = Long.parseLong(resource);
        } catch (NumberFormatException e) {
            return false;
        }
        var user = users.findById(actorId);
        if (user == null || !user.isEnabled()
                || (user.getRole() != Role.EMPLOYER && user.getRole() != Role.CLEANER)) {
            return false;
        }
        return OrderAccess.visible(orders.find(orderId), actorId, user.getRole());
    }

    private static void validateQuote(QuoteRow quote, Input input) {
        if (quote.getVersion() != input.version()) {
            throw ApiException.of(ErrorCode.QUOTE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch("/version", "报价版本已变化，请刷新后重试"));
        }
        if (!input.contentHash().equals(quote.getContentHash())) {
            throw ApiException.of(ErrorCode.QUOTE_VERSION_CONFLICT)
                    .field(FieldErrors.baselineMismatch("/contentHash", "报价基线内容已变化"));
        }
    }

    private static Input parseBody(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalid(FieldErrors.invalidType("/", "必须为对象"));
        }
        for (String field : body.propertyNames()) {
            if (!BODY_FIELDS.contains(field)) {
                throw ApiException.invalid(FieldErrors.unknownField("/" + field, "未知字段"));
            }
        }
        String quoteIdText = text(body, "quoteId");
        if (!quoteIdText.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/quoteId", "必须为无前导零的十进制正整数"));
        }
        long quoteId;
        try {
            quoteId = Long.parseLong(quoteIdText);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/quoteId", "超出支持的整数范围"));
        }
        String versionText = text(body, "version");
        if (!versionText.matches("[1-9][0-9]{0,9}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/version", "版本必须为无前导零的正整数字符串"));
        }
        int version;
        try {
            version = Integer.parseInt(versionText);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/version", "版本超出范围"));
        }
        String contentHash = text(body, "contentHash");
        if (!contentHash.matches("[a-f0-9]{64}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/contentHash", "必须为64位小写十六进制SHA-256"));
        }
        return new Input(quoteId, version, contentHash);
    }

    private static String text(JsonNode body, String field) {
        JsonNode node = body.get(field);
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/" + field));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/" + field));
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/" + field, "必须为字符串"));
        }
        return node.asString();
    }

    private record Input(long quoteId, int version, String contentHash) {
    }
}
