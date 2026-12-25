package com.jingjia.server.analysis;

import com.jingjia.ai.analysis.QuoteAnalyzer;
import com.jingjia.server.ai.BookingAiConfiguration;
import com.jingjia.server.ai.BookingAiProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.net.URI;

@Configuration
public class AnalysisConfiguration {

    @Bean
    @ConditionalOnMissingBean(QuoteAnalyzer.class)
    QuoteAnalyzer quoteAnalyzer(BookingAiProperties properties, Environment env) {
        if (!properties.getQuote().isEnabled()) {
            return (quote, candidates) -> {
                throw com.jingjia.common.error.ApiException.of(
                        com.jingjia.common.error.ErrorCode.AI_UNAVAILABLE);
            };
        }
        String secret = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_API_KEY"),
                env.getProperty("spring.ai.chat.api-key"));
        if (secret == null) {
            throw new IllegalStateException("Quote AI enabled but MODEL_API_KEY missing");
        }
        String baseUrl = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_BASE_URL"),
                env.getProperty("spring.ai.chat.base-url"),
                "https://api.deepseek.com");
        String model = BookingAiConfiguration.firstNonBlank(
                env.getProperty("MODEL_NAME"),
                env.getProperty("spring.ai.chat.model"),
                "deepseek-chat");
        return com.jingjia.ai.analysis.SpringQuoteAnalyzer.deepSeek(
                URI.create(baseUrl), secret, model, properties.timeout());
    }
}
