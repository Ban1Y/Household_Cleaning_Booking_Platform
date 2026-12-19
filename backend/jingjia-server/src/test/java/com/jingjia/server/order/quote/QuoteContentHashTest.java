package com.jingjia.server.order.quote;

import com.jingjia.server.command.RequestDigest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuoteContentHashTest {

    @Test
    void matchesSpecificationSample() {
        RequestDigest digest = new RequestDigest(new ObjectMapper());
        QuoteItemSnapshot item = new QuoteItemSnapshot(
                "DAILY_CLEAN", "1", "日常保洁", "AREA_TIER", "89.50",
                "168.00", "CNY", 1, 150, 150, false);
        assertEquals("c6849309b2138c07b85dadeac5cab1e248dec0896380e75cf98f968da755aeaa",
                QuoteContentHash.compute(digest, "INITIAL", List.of(item)));
    }

    @Test
    void sortsItemsByLineKeyBeforeHashing() {
        RequestDigest digest = new RequestDigest(new ObjectMapper());
        QuoteItemSnapshot first = new QuoteItemSnapshot(
                "A_FIRST", "1", "日常保洁", "AREA_TIER", "89.50",
                "168.00", "CNY", 1, 150, 150, false);
        QuoteItemSnapshot second = new QuoteItemSnapshot(
                "B_SECOND", "3", "厨房深度清洁", "FIXED", "89.50",
                "168.00", "CNY", 1, 90, 90, true);
        assertEquals(
                QuoteContentHash.compute(digest, "EXTRA", List.of(first, second)),
                QuoteContentHash.compute(digest, "EXTRA", List.of(second, first)));
    }
}
