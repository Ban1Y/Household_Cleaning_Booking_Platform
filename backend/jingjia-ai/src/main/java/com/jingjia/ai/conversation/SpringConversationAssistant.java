package com.jingjia.ai.conversation;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.memory.repository.jdbc.JdbcChatMemoryRepository;
import org.springframework.ai.chat.memory.repository.jdbc.MysqlChatMemoryRepositoryDialect;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 标准 Memory/Advisor/JDBC 持久化；网络调用使用逐请求临时记忆，防止失败或旧请求污染已提交记忆。 */
public final class SpringConversationAssistant implements ConversationAssistant {

    private static final int TOOL_BUDGET = 3;
    private static final int MAX_MESSAGES = 12;
    private static final int MAX_TOOL_RESULT = 20_000;

    private final ChatModel model;
    private final JdbcChatMemoryRepository repository;
    private final boolean enabled;
    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    public SpringConversationAssistant(ChatModel model, JdbcTemplate jdbc,
                                       PlatformTransactionManager manager) {
        this.model = model == null ? null : new ToolContentCompatibleModel(model);
        this.enabled = model != null;
        var dialect = new MysqlChatMemoryRepositoryDialect() {
            private String lower(String sql) {
                return sql.replace("SPRING_AI_CHAT_MEMORY", "spring_ai_chat_memory");
            }

            @Override
            public String getSelectMessagesSql() {
                return lower(super.getSelectMessagesSql());
            }

            @Override
            public String getInsertMessageSql() {
                return lower(super.getInsertMessageSql());
            }

            @Override
            public String getSelectConversationIdsSql() {
                return lower(super.getSelectConversationIdsSql());
            }

            @Override
            public String getDeleteMessagesSql() {
                return lower(super.getDeleteMessagesSql());
            }
        };
        this.repository = JdbcChatMemoryRepository.builder()
                .jdbcTemplate(jdbc)
                .dialect(dialect)
                .transactionManager(manager)
                .build();
    }

    public static ChatModel deepSeek(URI url, String key, String name, Duration timeout) {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        var api = org.springframework.ai.deepseek.api.DeepSeekApi.builder()
                .baseUrl(url.toString())
                .apiKey(key)
                .restClientBuilder(org.springframework.web.client.RestClient.builder()
                        .requestFactory(factory))
                .build();
        return org.springframework.ai.deepseek.DeepSeekChatModel.builder()
                .deepSeekApi(api)
                .options(org.springframework.ai.deepseek.DeepSeekChatOptions.builder()
                        .model(name)
                        .disableThinking()
                        .maxTokens(4096)
                        .build())
                .retryTemplate(new org.springframework.core.retry.RetryTemplate(
                        org.springframework.core.retry.RetryPolicy.builder().maxRetries(0).build()))
                .build();
    }

    private record Result(
            String conversationId,
            Reply reply,
            List<Message> messages,
            List<String> toolEvidence,
            List<String> toolCalls,
            List<String> citations,
            List<Map<String, String>> citationDetails) implements Prepared {

        @Override
        public String modelId() {
            return null;
        }
    }

    @Override
    public Prepared prepare(String conversationId, String trustedFacts, String message, ReadTools port) {
        if (!enabled) {
            throw new IllegalStateException("Conversation AI disabled");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Model invocation must be outside transaction");
        }
        var staged = MessageWindowChatMemory.builder().maxMessages(MAX_MESSAGES).build();
        var history = repository.findByConversationId(conversationId);
        if (!history.isEmpty()) {
            staged.add(conversationId, history);
        }
        var tools = new ScopedTools(port, json);
        var converter = new BeanOutputConverter<>(Reply.class, json);
        String system;
        try {
            system = new ClassPathResource("prompts/assistant-conversation-v1.st")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Conversation prompt missing", e);
        }
        int first = org.springframework.core.Ordered.HIGHEST_PRECEDENCE;
        var toolAdvisor = ToolCallingAdvisor.builder()
                .advisorOrder(first + 20)
                .toolExecutionEligibilityChecker(response ->
                        response.hasToolCalls()
                                && tools.calls.size()
                                + response.getResults().stream()
                                .mapToInt(g -> g.getOutput().getToolCalls().size())
                                .sum() <= TOOL_BUDGET)
                .build();
        Reply answer = ChatClient.builder(model)
                .defaultAdvisors(
                        MessageChatMemoryAdvisor.builder(staged)
                                .order(first + 10)
                                .build(),
                        toolAdvisor)
                .build()
                .prompt()
                .system(s -> s.text(system).param("facts", trustedFacts))
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .tools(tools)
                .user(message)
                .call()
                .entity(converter);
        if (answer == null || answer.reply() == null || answer.reply().isBlank()
                || answer.reply().length() > 1200
                || answer.updates() == null || answer.updates().size() > 20) {
            throw new IllegalArgumentException("Invalid conversation response");
        }
        var messages = new ArrayList<Message>(staged.get(conversationId));
        if (!messages.isEmpty()
                && messages.getLast().getMessageType() == MessageType.ASSISTANT) {
            messages.set(messages.size() - 1, new AssistantMessage(answer.reply()));
        }
        List<Map<String, String>> details = tools.citationDetails();
        List<String> citations = details.stream()
                .map(json::writeValueAsString)
                .toList();
        return new Result(conversationId, answer, List.copyOf(messages),
                List.copyOf(tools.evidence), List.copyOf(tools.calls),
                citations, details);
    }

    @Override
    public void commit(Prepared prepared) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Memory commit requires fenced transaction");
        }
        if (!(prepared instanceof Result result)) {
            throw new IllegalArgumentException("Foreign memory result");
        }
        repository.saveAll(result.conversationId(), result.messages());
    }

    @Override
    public void clear(String conversationId) {
        repository.deleteByConversationId(conversationId);
    }

    /** DeepSeek 2.0.1 重发工具轮次时要求 assistant 文本非 null；保留工具调用，只规范化空文本。 */
    private record ToolContentCompatibleModel(ChatModel delegate) implements ChatModel {

        @Override
        public org.springframework.ai.chat.model.ChatResponse call(
                org.springframework.ai.chat.prompt.Prompt prompt) {
            var messages = prompt.getInstructions().stream()
                    .map(m -> {
                        if (m instanceof AssistantMessage a && a.getText() == null
                                && !a.getToolCalls().isEmpty()) {
                            return (Message) AssistantMessage.builder()
                                    .content("")
                                    .properties(a.getMetadata())
                                    .toolCalls(a.getToolCalls())
                                    .media(a.getMedia())
                                    .build();
                        }
                        return m;
                    })
                    .toList();
            return delegate.call(new org.springframework.ai.chat.prompt.Prompt(messages, prompt.getOptions()));
        }

        @Override
        public org.springframework.ai.chat.prompt.ChatOptions getOptions() {
            return delegate.getOptions();
        }

        @Override
        public org.springframework.ai.chat.prompt.ChatOptions getDefaultOptions() {
            return delegate.getDefaultOptions();
        }
    }

    /** 身份来自服务端闭包，模型不能指定 actor；调用结果受字节预算与工具次数预算约束。 */
    public static final class ScopedTools {

        private final ReadTools port;
        private final JsonMapper json;
        final List<String> evidence = new ArrayList<>();
        final List<String> calls = new ArrayList<>();
        private final List<Map<String, String>> citations = new ArrayList<>();

        public ScopedTools(ReadTools port, JsonMapper json) {
            this.port = port;
            this.json = json;
        }

        private String call(String name, java.util.function.Supplier<String> action) {
            if (Thread.currentThread().isInterrupted() || calls.size() >= TOOL_BUDGET) {
                throw new IllegalStateException("Tool budget exceeded");
            }
            calls.add(name);
            String result = action.get();
            if (result == null || result.length() > MAX_TOOL_RESULT) {
                throw new IllegalStateException("Tool result budget exceeded");
            }
            evidence.add(result);
            if ("searchKnowledge".equals(name)) {
                collectCitations(result);
            }
            return result;
        }

        private void collectCitations(String result) {
            try {
                var node = json.readTree(result);
                if (!node.isObject() || !node.path("citations").isArray()) {
                    return;
                }
                List<Map<String, String>> parsed =
                        json.convertValue(node.path("citations"), new TypeReference<>() {
                        });
                for (Map<String, String> citation : parsed) {
                    if (citation == null) {
                        continue;
                    }
                    String documentKey = citation.get("documentKey");
                    String version = citation.get("version");
                    String title = citation.get("title");
                    String sourceLocator = citation.get("sourceLocator");
                    if (documentKey == null || version == null || title == null || sourceLocator == null) {
                        continue;
                    }
                    boolean exists = citations.stream().anyMatch(c ->
                            documentKey.equals(c.get("documentKey"))
                                    && version.equals(c.get("version"))
                                    && sourceLocator.equals(c.get("sourceLocator"))
                                    && title.equals(c.get("title")));
                    if (!exists) {
                        Map<String, String> ordered = new LinkedHashMap<>();
                        ordered.put("documentKey", documentKey);
                        ordered.put("version", version);
                        ordered.put("title", title);
                        ordered.put("sourceLocator", sourceLocator);
                        citations.add(ordered);
                    }
                }
            } catch (RuntimeException ignored) {
                // 工具输出格式异常时不伪造引用
            }
        }

        List<Map<String, String>> citationDetails() {
            return List.copyOf(citations);
        }

        @Tool(description = "查询当前雇主自己的房屋列表，返回 houseId、label、layout、areaSqm、address")
        public String myHouses() {
            return call("myHouses", port::myHouses);
        }

        @Tool(description = "查询当前启用的保洁项目目录、计价模式、阶梯价和工时")
        public String serviceCatalog() {
            return call("serviceCatalog", port::serviceCatalog);
        }

        @Tool(description = "检索当前启用的保洁知识库片段（RAG），返回 hits 与 citations；没有命中或未启用时如实返回空")
        public String searchKnowledge(
                @ToolParam(description = "要检索的保洁知识问题或关键词") String query,
                @ToolParam(required = false, description = "当前对话已选择的保洁项目ID列表，可为空") List<String> serviceItemIds) {
            return call("searchKnowledge", () -> port.searchKnowledge(serviceItemIds, query));
        }

        @Tool(description = "查询当前雇主自己的订单摘要；orderId 为空时返回最近 5 条，不能查别人的订单")
        public String orderSummary(
                @ToolParam(required = false, description = "订单ID，可为空") String orderId) {
            return call("orderSummary", () -> port.orderSummary(orderId));
        }

        @Tool(description = "按当前已收集的 facts 与启用目录生成报价参考草稿，仅供核对，不落库、不创建或批准报价")
        public String quoteDraft(
                @ToolParam(description = "已选择的保洁项目ID列表") List<String> serviceItemIds) {
            return call("quoteDraft", () -> port.quoteDraft(serviceItemIds));
        }
    }
}
