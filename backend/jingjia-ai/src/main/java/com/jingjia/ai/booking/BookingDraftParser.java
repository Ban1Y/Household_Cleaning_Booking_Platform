package com.jingjia.ai.booking;

import java.time.Instant;

public interface BookingDraftParser {

    Parsed parse(String text, Instant now, String timeZone);

    default Parsed parse(String text, Instant now, String timeZone, String catalogSummary) {
        return parse(text, now, timeZone);
    }

    record Parsed(
            BookingDraft draft,
            String modelId,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
    }
}
