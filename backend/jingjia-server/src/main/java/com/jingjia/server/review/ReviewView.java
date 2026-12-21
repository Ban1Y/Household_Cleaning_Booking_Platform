package com.jingjia.server.review;

import com.jingjia.server.web.UtcTimes;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/** 评价视图（规格 §6.8 ReviewView）。 */
public record ReviewView(
        String reviewId,
        String orderId,
        int rating,
        String content,
        List<String> tags,
        boolean anonymous,
        String createdAt) {

    public static ReviewView from(ReviewRow row, ObjectMapper objectMapper) {
        List<String> tags = row.getTags() == null
                ? List.of()
                : objectMapper.readValue(row.getTags(), new TypeReference<List<String>>() {
                });
        return new ReviewView(
                String.valueOf(row.getId()),
                String.valueOf(row.getOrderId()),
                row.getRating(),
                row.getContent(),
                tags,
                row.isAnonymous(),
                UtcTimes.format(row.getCreatedAt()));
    }
}
