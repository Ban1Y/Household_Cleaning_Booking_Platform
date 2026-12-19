package com.jingjia.server.order.quote;

import com.jingjia.server.command.RequestDigest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 报价 contentHash 固定契约（规格 §4.6.2）。 */
public final class QuoteContentHash {

    private QuoteContentHash() {
    }

    public static String compute(RequestDigest digest, String purpose, List<QuoteItemSnapshot> items) {
        List<QuoteItemSnapshot> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparing(QuoteItemSnapshot::lineKey));
        List<Map<String, Object>> rows = new ArrayList<>(sorted.size());
        for (QuoteItemSnapshot item : sorted) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("areaSqm", item.areaSqm());
            row.put("currency", item.currency());
            row.put("durationMinutes", item.durationMinutes());
            row.put("isExtra", item.isExtra());
            row.put("lineKey", item.lineKey());
            row.put("lineMinutes", item.lineMinutes());
            row.put("nameSnapshot", item.nameSnapshot());
            row.put("pricingMode", item.pricingMode());
            row.put("quantity", item.quantity());
            row.put("serviceItemId", item.serviceItemId());
            row.put("unitPrice", item.unitPrice());
            rows.add(row);
        }
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("purpose", purpose);
        content.put("items", rows);
        return digest.contentHash(content);
    }
}
