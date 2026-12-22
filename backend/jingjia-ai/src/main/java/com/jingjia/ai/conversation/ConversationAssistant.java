package com.jingjia.ai.conversation;

import java.util.List;

/** server 只使用业务端口；会话记忆、Advisor 与工具循环的 Spring AI 类型留在 ai 模块。 */
public interface ConversationAssistant {

    record Update(String field, String value, String evidence) {
    }

    record Reply(String reply, List<Update> updates) {
    }

    interface Prepared {
        Reply reply();

        List<String> toolEvidence();

        List<String> toolCalls();

        List<String> citations();
    }

    interface ReadTools {
        String myHouses();

        String serviceCatalog();

        String searchKnowledge(List<String> serviceItemIds, String query);

        String orderSummary(String orderId);

        String quoteDraft(List<String> serviceItemIds);
    }

    Prepared prepare(String conversationId, String trustedFacts, String message, ReadTools tools);

    /** 仅在 server 已验证本次领取 token 的结果事务内调用；不调用模型。 */
    void commit(Prepared prepared);

    void clear(String conversationId);
}
