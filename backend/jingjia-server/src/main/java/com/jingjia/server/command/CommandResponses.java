package com.jingjia.server.command;

import com.jingjia.server.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

import java.net.URI;

/**
 * 把 {@link CommandResult} 拼成 HTTP 响应。重放时附带 {@code Idempotency-Replayed: true}
 * 与 {@code Original-Request-Id: <原 requestId>}；响应体中的 requestId 使用本次请求的编号。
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
        return builder.body(ApiResponse.of(request, result.data()));
    }
}
