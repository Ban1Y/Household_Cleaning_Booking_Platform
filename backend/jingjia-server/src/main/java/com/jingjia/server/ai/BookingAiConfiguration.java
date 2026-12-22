package com.jingjia.server.ai;

import com.jingjia.ai.booking.BookingDraftParser;
import com.jingjia.ai.booking.SpringBookingDraftParser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.net.URI;

@Configuration
@EnableConfigurationProperties(BookingAiProperties.class)
public class BookingAiConfiguration {

    @Bean
    @ConditionalOnMissingBean(BookingDraftParser.class)
    BookingDraftParser bookingDraftParser(BookingAiProperties properties, Environment env) {
        if (!properties.isEnabled()) {
            return (text, now, timeZone) -> {
                throw new IllegalStateException("Booking AI disabled");
            };
        }
        String secret = firstNonBlank(
                env.getProperty("MODEL_API_KEY"),
                env.getProperty("spring.ai.chat.api-key"));
        if (secret == null) {
            throw new IllegalStateException("Booking AI enabled but MODEL_API_KEY missing");
        }
        String baseUrl = firstNonBlank(
                env.getProperty("MODEL_BASE_URL"),
                env.getProperty("spring.ai.chat.base-url"),
                "https://api.deepseek.com");
        String model = firstNonBlank(
                env.getProperty("MODEL_NAME"),
                env.getProperty("spring.ai.chat.model"),
                "deepseek-chat");
        return SpringBookingDraftParser.deepSeek(
                URI.create(baseUrl), secret, model, properties.timeout());
    }

    public static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        }
        return null;
    }
}
