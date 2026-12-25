package com.jingjia.server.order.quote;

import com.jingjia.server.catalog.MoneyFormat;
import com.jingjia.server.web.UtcTimes;

import java.util.List;

/** 报价视图（规格 §6.7 QuoteView）。 */
public record QuoteView(
        String quoteId,
        String orderId,
        String version,
        String purpose,
        String baseApprovedQuoteId,
        String status,
        String totalAmount,
        String currency,
        int totalMinutes,
        int addedMinutes,
        String targetEnd,
        String expiresAt,
        String submittedBy,
        String submittedAt,
        String confirmedBy,
        String confirmedAt,
        String terminalReason,
        String contentHash,
        List<QuoteItemSnapshot> items,
        Object analysis) {

    public static QuoteView from(QuoteRow row, List<QuoteItemSnapshot> items) {
        return from(row, items, null);
    }

    public static QuoteView from(QuoteRow row, List<QuoteItemSnapshot> items, Object analysis) {
        return new QuoteView(
                String.valueOf(row.getId()),
                String.valueOf(row.getOrderId()),
                String.valueOf(row.getVersion()),
                row.getPurpose(),
                nullableId(row.getBaseApprovedQuoteId()),
                row.getStatus(),
                MoneyFormat.format(row.getTotalAmount()),
                row.getCurrency(),
                row.getTotalMinutes(),
                row.getAddedMinutes(),
                UtcTimes.format(row.getTargetEnd()),
                UtcTimes.format(row.getExpiresAt()),
                String.valueOf(row.getSubmittedBy()),
                UtcTimes.format(row.getSubmittedAt()),
                nullableId(row.getConfirmedBy()),
                UtcTimes.format(row.getConfirmedAt()),
                row.getTerminalReason(),
                row.getContentHash(),
                items,
                analysis);
    }

    private static String nullableId(Long id) {
        return id == null ? null : String.valueOf(id);
    }
}
