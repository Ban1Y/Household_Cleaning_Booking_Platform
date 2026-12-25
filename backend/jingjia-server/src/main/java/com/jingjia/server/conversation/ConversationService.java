package com.jingjia.server.conversation;

import com.jingjia.ai.conversation.ConversationAssistant;
import com.jingjia.ai.knowledge.KnowledgeFiles;
import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.ai.AiAdmission;
import com.jingjia.server.ai.AiCallLogService;
import com.jingjia.server.ai.AiCallRow;
import com.jingjia.server.ai.BookingAiConfiguration;
import com.jingjia.server.ai.BookingAiProperties;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.command.IdempotencyKey;
import com.jingjia.server.knowledge.KnowledgeInputs;
import com.jingjia.server.web.UtcTimes;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class ConversationService {

    private static final String PROMPT_VERSION = "assistant-conversation-v1";
    private static final String SCENE = "HISTORY_QUESTION";
    private static final Set<String> CREATE_BODY_FIELDS = Set.of();
    private static final Set<String> SEND_BODY_FIELDS = Set.of("message", "expectedRevision");
    private static final Set<String> LIST_PARAMS = Set.of("page", "pageSize");

    private final ConversationMapper mapper;
    private final ConversationAssistant assistant;
    private final ConversationTools tools;
    private final CommandExecutor commands;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final BookingAiProperties properties;
    private final AiAdmission admission;
    private final AiCallLogService callLogs;
    private final Environment env;

    public ConversationService(ConversationMapper mapper, ConversationAssistant assistant,
                               ConversationTools tools, CommandExecutor commands,
                               ObjectMapper json, PlatformTransactionManager manager,
                               BookingAiProperties properties, AiAdmission admission,
                               AiCallLogService callLogs, Environment env) {
        this.mapper = mapper;
        this.assistant = assistant;
        this.tools = tools;
        this.commands = commands;
        this.json = json;
        this.tx = new TransactionTemplate(manager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.properties = properties;
        this.admission = admission;
        this.callLogs = callLogs;
        this.env = env;
    }

    public void require(long actor) {
        tools.role(actor);
        if (!properties.isEnabled()) {
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        }
    }

    public CommandResult create(long actor, JsonNode body, String rawKey, String requestId) {
        require(actor);
        if (body == null || !body.isObject()) {
            throw invalid("/", "必须为空对象");
        }
        for (String field : body.propertyNames()) {
            throw ApiException.invalid(FieldErrors.unknownField("/" + field, "未知字段"));
        }
        return commands.execute(
                CommandSpec.of("createConversation", "POST", "/api/v1/ai/conversations"),
                rawKey,
                Map.of(),
                requestId,
                () -> {
                    lockActor(actor);
                    if (mapper.count(actor) >= properties.getConversation().getMaxConversations()) {
                        throw ApiException.of(ErrorCode.CONVERSATION_LIMIT_REACHED);
                    }
                    var row = new ConversationMapper.Row();
                    row.publicId = UUID.randomUUID().toString();
                    row.actorId = actor;
                    row.facts = json.writeValueAsString(ConversationFacts.empty());
                    mapper.create(row);
                    return CommandOutcome.created(
                            "/api/v1/ai/conversations/" + row.publicId,
                            view(found(mapper.find(row.publicId, actor))),
                            String.valueOf(row.id));
                },
                (who, resource) -> {
                    if (resource == null) {
                        return false;
                    }
                    try {
                        return mapper.visible(Long.parseLong(resource), who) == 1;
                    } catch (NumberFormatException e) {
                        return false;
                    }
                });
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> list(long actor, MultiValueMap<String, String> query) {
        require(actor);
        if (query != null) {
            for (var entry : query.entrySet()) {
                if (!LIST_PARAMS.contains(entry.getKey()) || entry.getValue().size() != 1) {
                    throw ApiException.invalid(FieldErrors.notAllowed(
                            "/" + entry.getKey(), "未知或重复查询参数"));
                }
            }
        }
        int page = KnowledgeInputs.page(
                query == null ? null : query.getFirst("page"), "page", 1, 10000);
        int pageSize = KnowledgeInputs.page(
                query == null ? null : query.getFirst("pageSize"), "pageSize", 20, 100);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", mapper.list(actor, pageSize, (page - 1) * pageSize).stream()
                .map(this::view)
                .toList());
        result.put("page", page);
        result.put("pageSize", pageSize);
        result.put("total", mapper.count(actor));
        return result;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> get(long actor, String id) {
        require(actor);
        var row = found(mapper.find(publicId(id), actor));
        Map<String, Object> data = new LinkedHashMap<>(view(row));
        data.put("turns", mapper.history(row.id).stream()
                .map(this::turnView)
                .toList());
        return data;
    }

    private Map<String, Object> turnView(ConversationMapper.Turn turn) {
        JsonNode stored = turn.responseJson == null ? null : json.readTree(turn.responseJson);
        JsonNode data = stored == null ? null : stored.path("data");
        String reply = data != null && data.path("reply").isString()
                ? data.path("reply").asString() : "";
        JsonNode citations = data != null && data.path("citations").isArray()
                ? data.path("citations")
                : json.valueToTree(List.of());
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("message", turn.messageText);
        view.put("reply", reply);
        view.put("citations", citations);
        view.put("createdAt", UtcTimes.format(turn.createdAt));
        return view;
    }

    public void delete(long actor, String id) {
        require(actor);
        String conversation = publicId(id);
        tx.executeWithoutResult(status -> {
            lockActor(actor);
            var row = found(mapper.lock(conversation, actor));
            assistant.clear(conversation);
            mapper.delete(row.id);
        });
    }

    private record Claim(
            ConversationMapper.Row row,
            ConversationMapper.Turn turn,
            String token,
            CommandResult replay) {
    }

    public CommandResult send(long actor, String id, JsonNode body, String rawKey, String requestId) {
        require(actor);
        String conversation = publicId(id);
        String key = IdempotencyKey.parse(rawKey).value();
        validateSendBody(body);
        String message = message(body);
        String revisionText = revisionText(body);
        int expectedRevision;
        try {
            expectedRevision = Integer.parseInt(revisionText);
        } catch (NumberFormatException e) {
            throw invalid("/expectedRevision", "版本格式不合法");
        }
        String hash = KnowledgeFiles.hash("sendConversationMessage\nPOST\n"
                + "/api/v1/ai/conversations/" + conversation + "/messages\n"
                + message + "\n" + revisionText);
        Claim claim = tx.execute(status ->
                claim(actor, conversation, key, hash, message, expectedRevision));
        if (claim.replay() != null) {
            return claim.replay();
        }
        ConversationFacts factsBefore = json.readValue(claim.row().facts, ConversationFacts.class);
        long started = System.nanoTime();
        boolean modelAttempted = false;
        Future<ConversationAssistant.Prepared> future = null;
        AiAdmission.Permit permit = null;
        try {
            try {
                permit = admission.acquire();
            } catch (ApiException e) {
                fail(claim, e.errorCode(), "FAILED", false, message, started, actor);
                throw e;
            }
            modelAttempted = true;
            future = permit.submit(() -> assistant.prepare(
                    conversation,
                    claim.row().facts,
                    message,
                    tools.forActor(actor, factsBefore)));
            long timeoutMillis = properties.timeout().toMillis();
            ConversationAssistant.Prepared prepared =
                    future.get(timeoutMillis, TimeUnit.MILLISECONDS);
            ConversationFacts facts = factsBefore.apply(actor, message, prepared, tools);
            permit.close();
            permit = null;
            List<Map<String, String>> citations = citations(prepared);
            return tx.execute(status -> {
                lockActor(actor);
                var current = found(mapper.lock(conversation, actor));
                LocalDateTime now = mapper.now();
                if (!Objects.equals(current.claimToken, claim.token())
                        || current.leaseUntil == null
                        || !current.leaseUntil.isAfter(now)) {
                    throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT);
                }
                Map<String, Object> quoteDraft = null;
                if (!facts.serviceItemIds().isEmpty()) {
                    Map<String, Object> draft = tools.draft(facts.serviceItemIds(), facts.areaSqm());
                    if (draft != null && !draft.containsKey("error")) {
                        quoteDraft = draft;
                    }
                }
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("conversationId", conversation);
                data.put("revision", String.valueOf(current.revision + 1));
                data.put("reply", prepared.reply().reply());
                data.put("facts", facts);
                data.put("missingFields", facts.missing());
                data.put("toolCalls", prepared.toolCalls());
                data.put("citations", citations);
                data.put("quoteDraft", quoteDraft);
                recordSuccess(actor, prepared, message, started);
                assistant.commit(prepared);
                Map<String, Object> response = new LinkedHashMap<>();
                response.put("requestId", requestId);
                response.put("data", data);
                if (mapper.complete(current.id, claim.token(), json.writeValueAsString(facts)) != 1
                        || mapper.saveTurn(claim.turn().id, json.writeValueAsString(response)) != 1) {
                    throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT);
                }
                return new CommandResult(200, null, json.valueToTree(data), false, null);
            });
        } catch (TimeoutException e) {
            if (future != null) {
                future.cancel(true);
            }
            fail(claim, ErrorCode.AI_UNAVAILABLE, "TIMEOUT", modelAttempted, message, started, actor);
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        } catch (InterruptedException e) {
            if (future != null) {
                future.cancel(true);
            }
            Thread.currentThread().interrupt();
            fail(claim, ErrorCode.AI_UNAVAILABLE, "FAILED", modelAttempted, message, started, actor);
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        } catch (ExecutionException e) {
            boolean validation = isValidationFailure(e.getCause());
            fail(claim, ErrorCode.AI_UNAVAILABLE,
                    validation ? "VALIDATION_FAILED" : "FAILED",
                    modelAttempted, message, started, actor);
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        } catch (ApiException e) {
            fail(claim, e.errorCode(), "FAILED", modelAttempted, message, started, actor);
            throw e;
        } catch (IllegalArgumentException e) {
            fail(claim, ErrorCode.AI_UNAVAILABLE, "VALIDATION_FAILED",
                    modelAttempted, message, started, actor);
            throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
        } catch (RuntimeException e) {
            fail(claim, ErrorCode.RETRYABLE_STORAGE_ERROR, "FAILED",
                    modelAttempted, message, started, actor);
            throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
        } finally {
            if (permit != null) {
                permit.close();
            }
        }
    }

    private Claim claim(long actor, String id, String key, String hash, String text, int expected) {
        lockActor(actor);
        var row = found(mapper.lock(id, actor));
        var turn = mapper.turn(row.id, key);
        if (turn != null && !hash.equals(turn.requestHash)) {
            throw ApiException.of(ErrorCode.IDEMPOTENCY_KEY_REUSED)
                    .field(FieldErrors.conflict(FieldErrors.headerPath(IdempotencyKey.HEADER_NAME),
                            "幂等键已存在但请求摘要不同"));
        }
        if (turn != null && "SUCCEEDED".equals(turn.status)) {
            JsonNode old = json.readTree(turn.responseJson);
            return new Claim(row, turn, null,
                    new CommandResult(200, null, old.path("data"), true,
                            old.path("requestId").isString() ? old.path("requestId").asString() : null));
        }
        if (row.revision != expected) {
            throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch("/expectedRevision", "版本已变化，请刷新后重试"));
        }
        LocalDateTime now = mapper.now();
        boolean busy = row.claimToken != null && row.leaseUntil != null
                && row.leaseUntil.isAfter(now);
        if (busy) {
            throw ApiException.of(ErrorCode.RATE_LIMITED, "对话正在处理中，请稍后重试");
        }
        if (mapper.countSuccessfulTurns(row.id) >= properties.getConversation().getMaxTurns()) {
            throw ApiException.of(ErrorCode.CONVERSATION_LIMIT_REACHED,
                    "该对话已达 " + properties.getConversation().getMaxTurns() + " 轮上限，请新建对话");
        }
        if (mapper.recent(actor) >= properties.getConversation().getRateLimitPerMinute()) {
            throw ApiException.of(ErrorCode.RATE_LIMITED);
        }
        if (turn != null && ("RUNNING".equals(turn.status) || row.claimToken != null)) {
            mapper.expireTurns(row.id);
        }
        if (turn != null) {
            if (mapper.retry(turn.id) != 1) {
                throw ApiException.of(ErrorCode.AI_UNAVAILABLE);
            }
        } else {
            turn = new ConversationMapper.Turn();
            turn.conversationId = row.id;
            turn.requestKey = key;
            turn.requestHash = hash;
            turn.messageText = text;
            mapper.insertTurn(turn);
        }
        String token = UUID.randomUUID().toString();
        if (mapper.claim(row.id, token, properties.getConversation().getLeaseSeconds()) != 1) {
            throw ApiException.internal();
        }
        return new Claim(row, turn, token, null);
    }

    private void fail(Claim claim, ErrorCode error, String outcome, boolean logCall,
                      String message, long started, long actor) {
        try {
            tx.executeWithoutResult(status -> {
                if (logCall) {
                    recordFailure(actor, message, outcome, error.name(), started);
                }
                if (mapper.clearClaim(claim.row().id, claim.token()) == 1) {
                    mapper.failTurn(claim.turn().id, error.name());
                }
            });
        } catch (DataAccessException ignored) {
            // 租约到期后由回收调度恢复；不记录对话原文
        }
    }

    private void recordSuccess(long actor, ConversationAssistant.Prepared prepared,
                               String message, long started) {
        AiCallRow row = callRow(actor, message, "SUCCEEDED", null, started);
        String model = prepared.modelId();
        if (model != null && !model.isBlank() && model.length() <= 128) {
            row.modelId = model;
        }
        row.promptTokens = validTokens(prepared.promptTokens());
        row.completionTokens = validTokens(prepared.completionTokens());
        row.totalTokens = validTokens(prepared.totalTokens());
        callLogs.insert(row);
    }

    private void recordFailure(long actor, String message, String outcome,
                               String errorCode, long started) {
        callLogs.insert(callRow(actor, message, outcome, errorCode, started));
    }

    private AiCallRow callRow(long actor, String message, String outcome,
                              String errorCode, long started) {
        AiCallRow row = new AiCallRow();
        row.scene = SCENE;
        row.actorId = actor;
        row.inputHash = sha256(message);
        row.promptVersion = PROMPT_VERSION;
        row.modelId = resolveModelId();
        row.outcome = outcome;
        row.errorCode = errorCode;
        row.latencyMs = (int) Math.min(600_000L,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        return row;
    }

    private List<Map<String, String>> citations(ConversationAssistant.Prepared prepared) {
        List<Map<String, String>> result = new ArrayList<>();
        List<Map<String, String>> details = prepared.citationDetails();
        if (details != null && !details.isEmpty()) {
            addCitations(result, details);
            return List.copyOf(result);
        }
        if (prepared.citations() != null) {
            for (String raw : prepared.citations()) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                try {
                    Map<String, String> parsed = json.readValue(raw,
                            new TypeReference<Map<String, String>>() {
                            });
                    addCitation(result, parsed);
                } catch (RuntimeException ignored) {
                    // 非结构化引用不作为响应输出
                }
            }
        }
        return List.copyOf(result);
    }

    private static void addCitations(List<Map<String, String>> target,
                                     List<Map<String, String>> source) {
        for (Map<String, String> raw : source) {
            try {
                addCitation(target, raw);
            } catch (RuntimeException ignored) {
                // 忽略不完整引用
            }
        }
    }

    private static void addCitation(List<Map<String, String>> target, Map<String, String> raw) {
        if (raw == null) {
            return;
        }
        String documentKey = raw.get("documentKey");
        String version = raw.get("version");
        String title = raw.get("title");
        String sourceLocator = raw.get("sourceLocator");
        if (documentKey == null || version == null || title == null || sourceLocator == null) {
            return;
        }
        boolean exists = target.stream().anyMatch(c ->
                documentKey.equals(c.get("documentKey"))
                        && version.equals(c.get("version"))
                        && title.equals(c.get("title"))
                        && sourceLocator.equals(c.get("sourceLocator")));
        if (!exists) {
            Map<String, String> citation = new LinkedHashMap<>();
            citation.put("documentKey", documentKey);
            citation.put("version", version);
            citation.put("title", title);
            citation.put("sourceLocator", sourceLocator);
            target.add(citation);
        }
    }

    private String resolveModelId() {
        String model = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_NAME"),
                env.getProperty("spring.ai.chat.model"),
                "deepseek-chat");
        return model == null ? "deepseek-chat" : model;
    }

    private static Integer validTokens(Integer value) {
        return value != null && value >= 0 && value <= 1_000_000 ? value : null;
    }

    private static boolean isValidationFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof IllegalArgumentException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void validateSendBody(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw invalid("/", "必须为对象");
        }
        for (String field : body.propertyNames()) {
            if (!SEND_BODY_FIELDS.contains(field)) {
                throw ApiException.invalid(FieldErrors.unknownField("/" + field, "未知字段"));
            }
        }
    }

    private static String message(JsonNode body) {
        JsonNode node = body.get("message");
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/message"));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/message"));
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/message", "必须为字符串"));
        }
        String message = node.asString().strip();
        int length = message.codePointCount(0, message.length());
        if (length < 1 || length > 2000) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/message", "去除首尾空白后必须为1至2000字符"));
        }
        return message;
    }

    private static String revisionText(JsonNode body) {
        JsonNode node = body.get("expectedRevision");
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/expectedRevision"));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/expectedRevision"));
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType(
                    "/expectedRevision", "必须为字符串"));
        }
        String value = node.asString();
        if (!value.matches("0|[1-9][0-9]{0,8}")) {
            throw invalid("/expectedRevision", "版本格式不合法");
        }
        return value;
    }

    private void lockActor(long actor) {
        String role = mapper.lockActor(actor);
        if (role == null) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (!"EMPLOYER".equals(role)) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
    }

    private ConversationMapper.Row found(ConversationMapper.Row row) {
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return row;
    }

    private static String publicId(String id) {
        if (id == null || !id.matches(
                "[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")) {
            throw invalid("/conversationId", "对话ID不合法");
        }
        return id;
    }

    private static ApiException invalid(String path, String message) {
        return ApiException.invalid(FieldErrors.invalidFormat(path, message));
    }

    private Map<String, Object> view(ConversationMapper.Row row) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("conversationId", row.publicId);
        view.put("revision", String.valueOf(row.revision));
        view.put("facts", json.readTree(row.facts));
        view.put("createdAt", UtcTimes.format(row.createdAt));
        view.put("updatedAt", UtcTimes.format(row.updatedAt));
        return view;
    }
}
