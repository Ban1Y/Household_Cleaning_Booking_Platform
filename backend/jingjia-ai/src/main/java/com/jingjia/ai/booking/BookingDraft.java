package com.jingjia.ai.booking;

import java.math.BigDecimal;
import java.util.List;

/** 预约草稿模型输出结构；字段后处理在 server 侧完成。 */
public record BookingDraft(
        HouseHints houseHints,
        List<String> needs,
        String preferredTimeText,
        TimeRange preferredTimeRange,
        List<EvidenceSpan> evidenceSpans,
        List<String> limitations) {

    public record HouseHints(
            String layout,
            BigDecimal areaSqm,
            String labelHint,
            String addressHint) {
    }

    public record TimeRange(String earliest, String latest) {
    }

    /** Java 字符下标（UTF-16），左闭右开。 */
    public record EvidenceSpan(String field, int start, int end, String text) {
    }
}
