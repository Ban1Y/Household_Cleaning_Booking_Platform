package com.jingjia.server.review;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.InputValues;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;

/** 阿姨评价列表查询（规格 §6.8.3）。 */
@Service
public class CleanerReviewService {

    private static final Set<String> ALLOWED_PARAMS = Set.of("page", "pageSize");

    private final ReviewMapper reviews;
    private final UserMapper users;
    private final ObjectMapper objectMapper;

    public CleanerReviewService(ReviewMapper reviews, UserMapper users, ObjectMapper objectMapper) {
        this.reviews = reviews;
        this.users = users;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReviewListResult list(long actorId, String rawCleanerId, MultiValueMap<String, String> query) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        long cleanerId = InputValues.id(rawCleanerId, "cleanerId");
        if (reviews.countCleaner(cleanerId) == 0) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        Paging paging = parseQuery(query);
        List<ReviewView> items = reviews
                .listByCleaner(cleanerId, paging.pageSize(), (paging.page() - 1) * paging.pageSize())
                .stream()
                .map(row -> ReviewView.from(row, objectMapper))
                .toList();
        long total = reviews.countByCleaner(cleanerId);
        return new ReviewListResult(items, paging.page(), paging.pageSize(), total);
    }

    private static Paging parseQuery(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            if (!ALLOWED_PARAMS.contains(entry.getKey()) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + entry.getKey(), "本接口不接受该查询参数或重复参数"));
            }
        }
        return new Paging(
                parsePaging(query.getFirst("page"), "page", 1, 10000),
                parsePaging(query.getFirst("pageSize"), "pageSize", 20, 100));
    }

    private static int parsePaging(String raw, String field, int fallback, int max) {
        if (raw == null) {
            return fallback;
        }
        if (!raw.matches("[1-9][0-9]{0,8}")) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "分页参数超出范围"));
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "分页参数超出范围"));
        }
        if (value > max) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "分页参数超出范围"));
        }
        return value;
    }

    private record Paging(int page, int pageSize) {
    }
}
