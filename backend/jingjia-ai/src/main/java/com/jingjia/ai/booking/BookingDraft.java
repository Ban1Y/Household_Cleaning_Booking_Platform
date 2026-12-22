package com.jingjia.ai.booking;

import java.util.List;
import java.util.Map;

/** 预约草稿模型输出结构（字段后处理在 server 侧完成）。 */
public record BookingDraft(
        Map<String, Object> houseHints,
        List<String> needs,
        String preferredTimeText,
        Object preferredTimeRange,
        List<Map<String, Object>> evidenceSpans,
        List<String> limitations) {
}
