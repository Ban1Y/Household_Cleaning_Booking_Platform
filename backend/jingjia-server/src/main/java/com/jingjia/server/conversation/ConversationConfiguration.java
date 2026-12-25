package com.jingjia.server.conversation;

import com.jingjia.ai.conversation.ConversationAssistant;
import com.jingjia.ai.conversation.SpringConversationAssistant;
import com.jingjia.server.ai.BookingAiConfiguration;
import com.jingjia.server.ai.BookingAiProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.URI;

@Configuration
public class ConversationConfiguration {

    @Bean
    @ConditionalOnMissingBean(ConversationAssistant.class)
    ConversationAssistant conversationAssistant(BookingAiProperties properties,
                                                JdbcTemplate jdbc,
                                                PlatformTransactionManager tx,
                                                Environment env) {
        if (!properties.isEnabled()) {
            return new SpringConversationAssistant(null, jdbc, tx);
        }
        String secret = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_API_KEY"),
                env.getProperty("spring.ai.chat.api-key"));
        if (secret == null) {
            throw new IllegalStateException("Conversation AI enabled but MODEL_API_KEY missing");
        }
        String baseUrl = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_BASE_URL"),
                env.getProperty("spring.ai.chat.base-url"),
                "https://api.deepseek.com");
        String model = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_NAME"),
                env.getProperty("spring.ai.chat.model"),
                "deepseek-chat");
        return new SpringConversationAssistant(
                SpringConversationAssistant.deepSeek(
                        URI.create(baseUrl), secret, model, properties.timeout()),
                jdbc, tx);
    }
}
