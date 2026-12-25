package com.jingjia.server.conversation;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 回收超时租约占用的 RUNNING 轮次，保证后续同键或新键可以继续。 */
@Component
public class ConversationReaper {

    private final ConversationMapper mapper;
    private final TransactionTemplate tx;

    public ConversationReaper(ConversationMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.tx = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelayString = "${jingjia.tasks.conversation-reaper-tick:30s}",
            initialDelayString = "${jingjia.tasks.conversation-reaper-tick:30s}")
    public void reap() {
        tx.executeWithoutResult(status -> {
            mapper.reapExpiredTurns();
            mapper.reapExpiredClaims();
        });
    }
}
