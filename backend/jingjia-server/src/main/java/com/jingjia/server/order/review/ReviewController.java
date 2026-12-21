package com.jingjia.server.order.review;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.command.CommandResponses;
import com.jingjia.server.review.ReviewView;
import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/orders/{orderId}/review")
public class ReviewController {

    private final ReviewService service;

    public ReviewController(ReviewService service) {
        this.service = service;
    }

    /** 在请求体绑定前校验角色：只有归属雇主可发起评价。 */
    @ModelAttribute
    public void authorizeBeforeBody(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (!"POST".equals(request.getMethod())) {
            return;
        }
        service.currentRole(actorId(jwt));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<JsonNode>> create(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.create(actorId(jwt), orderId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ReviewView>> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.get(actorId(jwt), orderId)));
    }

    private static long actorId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }
}
