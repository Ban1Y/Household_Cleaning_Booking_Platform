package com.jingjia.ai.booking;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;

/** Spring AI 预约草稿解析适配器骨架；完整提示词与严格校验在 T7.5 落地。 */
public final class SpringBookingDraftParser implements BookingDraftParser {

    private final URI baseUrl;
    private final String modelId;

    private SpringBookingDraftParser(URI baseUrl, String modelId) {
        this.baseUrl = baseUrl;
        this.modelId = modelId;
    }

    public static BookingDraftParser deepSeek(URI baseUrl, String secret, String modelId,
                                               Duration timeout) {
        if (baseUrl == null || secret == null || secret.isBlank() || timeout == null) {
            throw new IllegalArgumentException("Invalid booking AI endpoint");
        }
        return new SpringBookingDraftParser(baseUrl, modelId);
    }

    @Override
    public Parsed parse(String text, Instant now, String timeZone) {
        throw new UnsupportedOperationException(
                "Booking draft AI parser is scheduled for T7.5 (baseUrl=" + baseUrl + ", model="
                        + modelId + ")");
    }
}
