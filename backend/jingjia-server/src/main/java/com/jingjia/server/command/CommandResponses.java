package com.jingjia.server.command;

import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.UUID;

/**
 * 把 {@link CommandResult} 拼成 HTTP 响应。重放时附带 {@code Idempotency-Replayed: true}
 * 与 {@code Original-Request-Id: <原 requestId>}；
 * 按规格 §3.4，重放返回原响应 JSON（含原 requestId），响应头 {@code X-Request-Id} 仍是本次请求编号。
 */
public final class CommandResponses {

    public static final String HEADER_REPLAYED = "Idempotency-Replayed";
    public static final String HEADER_ORIGINAL_REQUEST_ID = "Original-Request-Id";

    private CommandResponses() {
    }

    public static ResponseEntity<ApiResponse<JsonNode>> toEntity(CommandResult result, HttpServletRequest request) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(result.httpStatus())
                .cacheControl(CacheControl.noStore());

        if (result.location() != null) {
            builder.location(URI.create(result.location()));
        }
        if (result.replayed()) {
            builder.header(HEADER_REPLAYED, "true");
            if (result.originalRequestId() != null) {
                builder.header(HEADER_ORIGINAL_REQUEST_ID, result.originalRequestId());
            }
        }
        String requestId = result.replayed() && result.originalRequestId() != null
                ? result.originalRequestId()
                : RequestIdFilter.currentRequestId(request);
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
        }
        return builder.body(new ApiResponse<>(requestId, result.data()));
    }
}
